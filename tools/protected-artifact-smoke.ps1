[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string] $JarPath
)

$ErrorActionPreference = 'Stop'
$protectedArtifactSizeCeilingBytes = [int64]80000000
$resolvedJar = (Resolve-Path -LiteralPath $JarPath).Path
if (-not (Test-Path -LiteralPath $resolvedJar -PathType Leaf)) {
    throw "Shrunk artifact was not found: $JarPath"
}
$artifactLengthBytes = [int64](Get-Item -LiteralPath $resolvedJar).Length
if ($artifactLengthBytes -ge $protectedArtifactSizeCeilingBytes) {
    throw "Shrunk artifact is $artifactLengthBytes bytes; strict ceiling is $protectedArtifactSizeCeilingBytes bytes."
}

$jarCommand = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\jar.exe'
    if (Test-Path -LiteralPath $candidate) {
        $jarCommand = $candidate
    }
}
if (-not $jarCommand) {
    $jarCommand = (Get-Command jar.exe -ErrorAction SilentlyContinue).Source
}
if (-not $jarCommand) {
    throw 'JDK 25 jar.exe is required for protected-artifact-smoke.ps1.'
}

$entries = @(& $jarCommand tf $resolvedJar)
if ($LASTEXITCODE -ne 0) {
    throw "Could not list shrunk artifact: $resolvedJar"
}

$requiredEntries = @(
    'META-INF/legal/LICENSE',
    'META-INF/legal/NOTICE',
    'META-INF/legal/THIRD-PARTY-NOTICES.txt',
    'com/facturxutils/desktop/FacturxDesktopLauncher.class',
    'com/facturxutils/desktop/AboutPage.class',
    'com/facturxutils/core/FacturxService.class'
)
foreach ($entry in $requiredEntries) {
    if ($entries -notcontains $entry -and -not ($entry.EndsWith('/') -and ($entries | Where-Object { $_ -like "$entry*" }))) {
        throw "Shrunk artifact is missing required entry: $entry"
    }
}

# The universal profile intentionally packages all four supported JavaFX
# native payloads. Requiring a small, stable set of loader/rendering entries in
# every prefix catches classifier/resource regressions that a Windows-only
# smoke would miss.
$nativeRequirements = [ordered]@{
    'windows-x64' = @('glass.dll', 'javafx_font.dll', 'prism_sw.dll')
    'linux-x64' = @('libglass.so', 'libjavafx_font.so', 'libprism_sw.so')
    'linux-arm64' = @('libglass.so', 'libjavafx_font.so', 'libprism_sw.so')
    'macos-arm64' = @('libglass.dylib', 'libjavafx_font.dylib', 'libprism_sw.dylib', 'peppol-utils-dock.png')
}
foreach ($native in $nativeRequirements.GetEnumerator()) {
    $prefix = "META-INF/peppol-utils-natives/$($native.Key)/"
    if (-not ($entries | Where-Object { $_ -like "$prefix*" })) {
        throw "Shrunk artifact is missing native prefix: $prefix"
    }
    foreach ($entry in $native.Value) {
        $requiredNativeEntry = "$prefix$entry"
        if ($entries -notcontains $requiredNativeEntry) {
            throw "Shrunk artifact is missing native entry: $requiredNativeEntry"
        }
    }
}

$forbidden = @($entries | Where-Object {
    $_ -match '(^|/)src/(main|test)/|\.java$|(^|/)facturx-[^/]+/src/'
})
if ($forbidden.Count -gt 0) {
    throw "Shrunk artifact contains project source entries: $($forbidden -join ', ')"
}

function Get-ProbeProcessInfo {
    if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) {
        $getCimInstance = Get-Command Get-CimInstance -ErrorAction SilentlyContinue
        if ($getCimInstance) {
            try {
                return @(
                    Get-CimInstance Win32_Process -ErrorAction Stop | ForEach-Object {
                        [pscustomobject]@{
                            Id = [int]$_.ProcessId
                            ParentId = [int]$_.ParentProcessId
                            CommandLine = [string]$_.CommandLine
                        }
                    }
                )
            } catch {
                # Fall through to the portable ps implementation where available.
            }
        }
    }

    $psCommand = Get-Command ps -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $psCommand) {
        return @()
    }

    try {
        return @(& $psCommand.Path -eo 'pid=,ppid=,args=' 2>$null | ForEach-Object {
            if ($_ -match '^\s*(\d+)\s+(\d+)\s+(.*)$') {
                [pscustomobject]@{
                    Id = [int]$Matches[1]
                    ParentId = [int]$Matches[2]
                    CommandLine = [string]$Matches[3]
                }
            }
        })
    } catch {
        return @()
    }
}

$probeJarComparison = if ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) {
    [StringComparison]::OrdinalIgnoreCase
} else {
    [StringComparison]::Ordinal
}

function Test-ProbeJarCommandLine {
    param([AllowNull()][string] $CommandLine)

    if ([string]::IsNullOrEmpty($CommandLine)) {
        return $false
    }
    $index = $CommandLine.IndexOf($resolvedJar, $probeJarComparison)
    if ($index -lt 0) {
        return $false
    }
    $end = $index + $resolvedJar.Length
    return $end -eq $CommandLine.Length -or
        [char]::IsWhiteSpace($CommandLine[$end]) -or
        $CommandLine[$end] -eq '"'
}

# Preserve processes that were already using this artifact. The launcher starts
# a native-ready child JVM, so killing only Start-Process' direct PID can leave
# that child holding the JAR open and make the next replacement fail on Windows.
$baselineProbeProcessIds = @(
    Get-ProbeProcessInfo | Where-Object {
        $_.Id -ne $PID -and (Test-ProbeJarCommandLine $_.CommandLine)
    } | ForEach-Object { [int]$_.Id }
)

function Get-ProbeProcessTreeIds {
    param([int] $RootProcessId)

    $processInfo = @(Get-ProbeProcessInfo)
    $targets = @{}
    $rootProcess = Get-Process -Id $RootProcessId -ErrorAction SilentlyContinue
    if ($rootProcess) {
        $targets[$RootProcessId] = 0
    }

    # Prefer parent/child relationships while the launcher is still alive.
    # Command-line matching below covers children reparented after the launcher
    # exits (the behavior that previously leaked the native-ready JVM).
    $changed = $true
    while ($changed) {
        $changed = $false
        foreach ($item in $processInfo) {
            $id = [int]$item.Id
            $parentId = [int]$item.ParentId
            if ($id -eq $PID -or $baselineProbeProcessIds -contains $id -or $targets.ContainsKey($id)) {
                continue
            }
            if ($targets.ContainsKey($parentId)) {
                $targets[$id] = [int]$targets[$parentId] + 1
                $changed = $true
            }
        }
    }

    foreach ($item in $processInfo) {
        $id = [int]$item.Id
        if ($id -eq $PID -or $baselineProbeProcessIds -contains $id) {
            continue
        }
        if (Test-ProbeJarCommandLine $item.CommandLine) {
            if (-not $targets.ContainsKey($id)) {
                $targets[$id] = 0
            }
        }
    }

    $targets.GetEnumerator() |
        Sort-Object -Property Value -Descending |
        ForEach-Object { [int]$_.Key }
}

function Stop-ProbeProcessTree {
    param([int] $RootProcessId)

    # A short retry window handles the race between the launcher starting its
    # native-ready child and that child becoming visible to process listings.
    $emptyAttempts = 0
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        $targetIds = @(Get-ProbeProcessTreeIds $RootProcessId)
        foreach ($id in $targetIds) {
            Stop-Process -Id $id -Force -ErrorAction SilentlyContinue
        }
        if ($targetIds.Count -eq 0) {
            $emptyAttempts++
            if ($emptyAttempts -ge 1) {
                return
            }
        } else {
            $emptyAttempts = 0
        }
        Start-Sleep -Milliseconds 100
    }

    $remaining = @(Get-ProbeProcessTreeIds $RootProcessId)
    if ($remaining.Count -gt 0) {
        Write-Warning "Shrunk desktop smoke could not stop probe process IDs: $($remaining -join ', ')"
    }
}

function Invoke-ProtectedDynamicProbes {
    param([string] $Artifact)

    # Reuse the checked-in test-scope fixture factory so the probe remains
    # synthetic, deterministic, and free of customer files. The final JAR is
    # the only runtime dependency of the isolated probe. Development
    # dependencies are used only to prepare synthetic fixtures.
    $repository = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
    $desktopTestClasses = Join-Path $repository 'facturx-desktop\target\test-classes'
    $desktopClasses = Join-Path $repository 'facturx-desktop\target\classes'
    $probeClass = Join-Path $desktopTestClasses 'com\facturxutils\desktop\PerformanceProbe.class'
    if (-not (Test-Path -LiteralPath $probeClass -PathType Leaf)) {
        throw 'ProGuard dynamic smoke requires the test-scope PerformanceProbe; run package/test-compile first.'
    }
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else {
        (Get-Command java.exe -ErrorAction Stop).Source
    }
    if (-not (Test-Path -LiteralPath $java)) {
        throw "JDK 25 java.exe was not found: $java"
    }
    $releaseFile = Join-Path (Split-Path -Parent (Split-Path -Parent $java)) 'release'
    if (-not (Test-Path -LiteralPath $releaseFile) -or
        (Get-Content -Raw -LiteralPath $releaseFile) -notmatch 'JAVA_VERSION="25\.') {
        throw "ProGuard dynamic smoke requires JDK 25: $java"
    }
    $maven = Join-Path $repository 'mvnw.cmd'
    if (-not (Test-Path -LiteralPath $maven)) {
        throw "Maven wrapper was not found: $maven"
    }

    $tempRoot = Join-Path ([IO.Path]::GetTempPath()) ('peppol-utils-protected-probe-' + [Guid]::NewGuid().ToString('N'))
    $cpFile = Join-Path $tempRoot 'dependency-classpath.txt'
    $fixtureRoot = Join-Path $tempRoot 'fixtures'
    New-Item -ItemType Directory -Path $tempRoot | Out-Null
    try {
        Push-Location $repository
        try {
            & $maven -q -pl facturx-desktop -am test-compile dependency:build-classpath `
                '-Dmdep.includeScope=test' "-Dmdep.outputFile=$cpFile"
            if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $cpFile -PathType Leaf)) {
                throw 'Maven could not prepare the ProGuard dynamic probe class path.'
            }
            $dependencyClassPath = (Get-Content -Raw -LiteralPath $cpFile).Trim()
        } finally {
            Pop-Location
        }
        $separator = [IO.Path]::PathSeparator
        $fixtureClassPath = "$desktopTestClasses$separator$desktopClasses$separator$dependencyClassPath"
        $probeClasses = Join-Path $tempRoot 'probe-classes'
        $probePackage = Join-Path $probeClasses 'com\facturxutils\desktop'
        New-Item -ItemType Directory -Path $probePackage -Force | Out-Null
        $testPackage = Join-Path $desktopTestClasses 'com\facturxutils\desktop'
        foreach ($family in @('PerformanceProbe', 'PerformanceFixtureFactory')) {
            $familyClasses = @(Get-ChildItem -LiteralPath $testPackage -File |
                Where-Object { $_.Name -eq "$family.class" -or $_.Name.StartsWith($family + '$') })
            if (-not ($familyClasses | Where-Object { $_.Name -eq "$family.class" })) {
                throw "ProGuard probe helper is missing: $family.class"
            }
            foreach ($class in $familyClasses) {
                Copy-Item -LiteralPath $class.FullName -Destination $probePackage
            }
        }
        $probeClassPath = "$Artifact$separator$probeClasses"
        function Invoke-ProbeJson([string[]] $Arguments, [string] $Label) {
            $lines = @(& $java @Arguments 2>$null)
            if ($LASTEXITCODE -ne 0) {
                throw "ProGuard dynamic probe failed for $Label."
            }
            $line = $lines | Where-Object { $_ -match '^\s*\{' } | Select-Object -Last 1
            if ([string]::IsNullOrWhiteSpace($line)) {
                throw "ProGuard dynamic probe produced no JSON for $Label."
            }
            $result = $line | ConvertFrom-Json
            if ([string]$result.status -ne 'ok') {
                throw "ProGuard dynamic probe returned status $($result.status) for $Label."
            }
            return $result
        }

        $prepared = Invoke-ProbeJson @('-cp', $fixtureClassPath,
            'com.facturxutils.desktop.PerformanceProbe', '--command', 'prepare',
            '--fixture-root', $fixtureRoot) 'fixture preparation'
        if ([string]$prepared.correctnessToken -ne 'synthetic-peppol-utils-performance-v1') {
            throw 'ProGuard dynamic probe fixture token is not the expected synthetic value.'
        }

        $probes = [ordered]@{
            'xml-analysis-cii' = 'CII analysis and packaged field resources'
            'xml-analysis-ubl' = 'UBL analysis and packaged field resources'
            'xml-validation' = 'XML validation and phive resources'
            'visualize-en16931-2026' = 'Visualize of an EN 16931:2026 UBL invoice'
            'pdf-open' = 'PDF extraction and embedded XML resources'
        }
        foreach ($probe in $probes.GetEnumerator()) {
            $result = Invoke-ProbeJson @('-cp', $probeClassPath,
                'com.facturxutils.desktop.PerformanceProbe', '--command', 'probe',
                '--scenario', $probe.Key, '--fixture-root', $fixtureRoot) $probe.Value
            $details = $result.details
            switch ($probe.Key) {
                'xml-analysis-cii' {
                    if ([string]$details.syntax -ne 'cii' -or -not [bool]$details.hasPeppolDocumentType) {
                        throw 'ProGuard CII analysis probe returned incomplete dynamic-resource evidence.'
                    }
                }
                'xml-analysis-ubl' {
                    if ([string]$details.syntax -ne 'ubl' -or -not [bool]$details.hasPeppolDocumentType) {
                        throw 'ProGuard UBL analysis probe returned incomplete dynamic-resource evidence.'
                    }
                }
                'xml-validation' {
                    if ($null -eq $details.PSObject.Properties['issueCount']) {
                        throw 'ProGuard XML validation probe omitted issue-count evidence.'
                    }
                }
                'pdf-open' {
                    if ([int]$details.pageCount -ne 1 -or -not [bool]$details.hasEmbeddedXml) {
                        throw 'ProGuard PDF probe did not extract the synthetic embedded XML.'
                    }
                }
            }
        }
        Write-Host 'ProGuard dynamic probes passed: CII/UBL analysis, XML validation, EN 16931:2026 Visualize, and PDF extraction.'
    } finally {
        if (Test-Path -LiteralPath $tempRoot) {
            Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
}

# Start the actual final JAR, rather than classes or the unshrunk package.
# The universal launcher exits after handing off to its native-ready child, so
# the bounded probe follows both the direct process and a reparented child that
# still names this exact JAR on its command line.
$javaCommand = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java.exe -ErrorAction Stop).Source }
$stdoutLog = [IO.Path]::GetTempFileName()
$stderrLog = [IO.Path]::GetTempFileName()
$process = Start-Process -FilePath $javaCommand -ArgumentList @(
    '-Dprism.order=sw',
    '-Djava.awt.headless=true',
    '-jar', $resolvedJar
) -RedirectStandardOutput $stdoutLog -RedirectStandardError $stderrLog -PassThru
try {
    $deadline = [DateTime]::UtcNow.AddSeconds(10)
    $liveProbeIds = @()
    $nativeReadyChildren = @()
    do {
        $liveProbeIds = @(
            Get-ProbeProcessTreeIds $process.Id | Where-Object {
                $null -ne (Get-Process -Id $_ -ErrorAction SilentlyContinue)
            }
        )
        $nativeReadyChildren = @(
            Get-ProbeProcessInfo | Where-Object {
                $liveProbeIds -contains $_.Id -and
                $_.CommandLine -match '-Dpeppolutils\.native\.ready=true'
            }
        )
        if ($nativeReadyChildren.Count -gt 0) {
            break
        }
        Start-Sleep -Milliseconds 100
    } while ([DateTime]::UtcNow -lt $deadline)

    if ($nativeReadyChildren.Count -gt 0) {
        foreach ($child in $nativeReadyChildren) {
            if ($child.CommandLine -notmatch '(?<!\S)-Xmx512m(?!\S)' -or
                $child.CommandLine -notmatch '(?<!\S)-XX:ReservedCodeCacheSize=64m(?!\S)' -or
                $child.CommandLine -notmatch '(?<!\S)-XX:TieredStopAtLevel=1(?!\S)') {
                throw "Native-ready desktop child is missing the default memory budget: $($child.CommandLine)"
            }
        }
        if (-not $process.WaitForExit(5000)) {
            throw "Shrunk desktop launcher did not exit after starting its native-ready child."
        }
        Write-Host "Shrunk desktop child remained alive in process IDs: $($nativeReadyChildren.Id -join ', ')"
    } elseif ($liveProbeIds.Count -gt 0) {
        Write-Host "Shrunk desktop launcher remained alive in process IDs: $($liveProbeIds -join ', ')"
    } else {
        $output = @(
            Get-Content -Raw -LiteralPath $stdoutLog -ErrorAction SilentlyContinue
            Get-Content -Raw -LiteralPath $stderrLog -ErrorAction SilentlyContinue
        ) -join "`n"
        # A window that exits is a failure on an interactive desktop. Only a runner without one (session 0,
        # a service, as on CI) may stop at the platform toolkit, and even there a shrinking defect, which
        # this smoke exists to catch, must not pass because its stack trace happens to mention Glass.
        $headlessRunner = ((Get-Process -Id $PID).SessionId -eq 0) -or (-not [Environment]::UserInteractive)
        $toolkitMessage = $output -match '(?i)(headless|display|glass|monocle|toolkit)'
        $crashMarker = $output -match '(?i)(NoClassDefFoundError|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|VerifyError|ExceptionInInitializerError|IncompatibleClassChangeError|OutOfMemoryError)'
        if (-not $headlessRunner) {
            throw "Shrunk desktop exited on an interactive desktop: $output"
        }
        if (-not $toolkitMessage -or $crashMarker) {
            throw "Shrunk desktop startup left no live launcher or child process: $output"
        }
        Write-Warning "Desktop GUI startup reached the platform toolkit but this runner is headless."
    }
} finally {
    Stop-ProbeProcessTree $process.Id
    Remove-Item -LiteralPath $stdoutLog, $stderrLog -Force -ErrorAction SilentlyContinue
}

Invoke-ProtectedDynamicProbes $resolvedJar

Write-Host "Shrunk artifact smoke passed: $resolvedJar"

[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $InstallerPath,

    [Parameter(Mandatory = $true)]
    [string] $ExpectedVersion
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$installer = [IO.Path]::GetFullPath($InstallerPath)
if (-not [IO.File]::Exists($installer)) {
    throw "Windows installer was not found: $installer"
}

foreach ($artifact in @(
    $installer,
    (Join-Path (Split-Path -Parent $installer) "fakt-utils-$ExpectedVersion.jar")
)) {
    foreach ($suffix in @('.sha256', '.build.json')) {
        if (-not [IO.File]::Exists($artifact + $suffix)) {
            throw "Release sidecar is missing: $artifact$suffix"
        }
    }
    $expectedHash = ((Get-Content -Raw -LiteralPath ($artifact + '.sha256')).Split(' ')[0]).Trim()
    $actualHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $artifact).Hash.ToLowerInvariant()
    if ($expectedHash -ne $actualHash) {
        throw "Release sidecar hash does not match: $artifact"
    }
}

$installRoot = Join-Path ([IO.Path]::GetTempPath()) ('peppol-utils-install-' + [Guid]::NewGuid().ToString('N'))
$startupProcess = $null
$installed = $false

function Get-PeppolUninstallEntry {
    $roots = @(
        'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*',
        'HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*'
    )
    Get-ItemProperty -Path $roots -ErrorAction SilentlyContinue |
        Where-Object {
            $_.PSObject.Properties['DisplayName'] -and $_.PSObject.Properties['InstallLocation'] -and
            $_.DisplayName -eq 'Fakt-utils' -and
            -not [string]::IsNullOrWhiteSpace([string]$_.InstallLocation) -and
            [IO.Path]::GetFullPath([string]$_.InstallLocation).TrimEnd('\') -eq
                [IO.Path]::GetFullPath($installRoot).TrimEnd('\')
        } |
        Select-Object -First 1
}

function Stop-InstalledProcesses {
    Get-CimInstance Win32_Process -ErrorAction SilentlyContinue |
        Where-Object {
            $_.ExecutablePath -and
            $_.ExecutablePath.StartsWith($installRoot, [StringComparison]::OrdinalIgnoreCase)
        } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

try {
    $install = Start-Process -FilePath $installer -ArgumentList @(
        '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-', "/DIR=$installRoot"
    ) -WindowStyle Hidden -Wait -PassThru
    if ($install.ExitCode -ne 0) {
        throw "Installer returned exit code $($install.ExitCode)."
    }
    $installed = $true

    # One native executable is both the window and the worker; the JavaFX DLLs and the trust
    # store sit beside it, and no private Java runtime or JAR is installed.
    $exe = Join-Path $installRoot 'Fakt-utils.exe'
    foreach ($required in @(
        $exe,
        (Join-Path $installRoot 'LICENSE'),
        (Join-Path $installRoot 'NOTICE'),
        (Join-Path $installRoot 'THIRD-PARTY-NOTICES.txt'),
        (Join-Path $installRoot 'cacerts'),
        (Join-Path $installRoot 'javafx\glass.dll'),
        (Join-Path $installRoot 'javafx\prism_d3d.dll'),
        (Join-Path $installRoot 'javafx\javafx_font.dll')
    )) {
        if (-not [IO.File]::Exists($required)) {
            throw "Installed native desktop file is missing: $required"
        }
    }
    foreach ($leftover in @('runtime', 'app', 'native-worker', 'Peppol-utils-worker.exe', 'EULA.txt')) {
        if (Test-Path -LiteralPath (Join-Path $installRoot $leftover)) {
            throw "Installed application contains a file of the former layout: $leftover"
        }
    }

    $entry = Get-PeppolUninstallEntry
    if (-not $entry -or [string]$entry.DisplayVersion -ne $ExpectedVersion) {
        throw 'Installed application registry metadata is missing or has the wrong version.'
    }

    # The desktop starts a copy of itself as the worker: a missing job directory ends it with 2.
    $missingJob = Join-Path ([IO.Path]::GetTempPath()) ('peppol-utils-missing-job-' + [Guid]::NewGuid().ToString('N'))
    $worker = Start-Process -FilePath $exe -ArgumentList @('--job', $missingJob) -WindowStyle Hidden -PassThru
    if (-not $worker.WaitForExit(15000)) {
        Stop-Process -Id $worker.Id -Force -ErrorAction SilentlyContinue
        throw 'Installed worker did not exit within 15 seconds.'
    }
    if ($worker.ExitCode -ne 2) {
        throw "Installed worker returned $($worker.ExitCode), expected 2."
    }

    $startupProcess = Start-Process -FilePath $exe -WindowStyle Hidden -PassThru
    Start-Sleep -Seconds 8
    $liveInstalledProcesses = @(Get-CimInstance Win32_Process | Where-Object {
        $_.ExecutablePath -and
        $_.ExecutablePath.StartsWith($installRoot, [StringComparison]::OrdinalIgnoreCase)
    })
    if ($liveInstalledProcesses.Count -eq 0) {
        throw 'Installed desktop did not remain alive for the startup smoke interval.'
    }
} finally {
    Stop-InstalledProcesses
    if ($installed) {
        $uninstaller = Join-Path $installRoot 'unins000.exe'
        if (-not [IO.File]::Exists($uninstaller)) {
            throw 'Uninstaller is missing from the installed application.'
        }
        $uninstall = Start-Process -FilePath $uninstaller -ArgumentList @(
            '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART'
        ) -WindowStyle Hidden -Wait -PassThru
        if ($uninstall.ExitCode -ne 0) {
            throw "Uninstaller returned $($uninstall.ExitCode)."
        }
        for ($attempt = 0; $attempt -lt 20 -and (Test-Path -LiteralPath $installRoot); $attempt++) {
            Start-Sleep -Milliseconds 500
        }
        if (Test-Path -LiteralPath $installRoot) {
            throw 'Installer directory remains after uninstall.'
        }
        if (Get-PeppolUninstallEntry) {
            throw 'Uninstall registry entry remains after uninstall.'
        }
    }
}

Write-Host "Windows installer smoke passed: install, layout, metadata, worker, startup, and uninstall ($installer)"

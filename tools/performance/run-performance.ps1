[CmdletBinding()]
param(
    [ValidateSet('Quick', 'Full', 'Diagnostic')]
    [string]$Mode = 'Quick',
    [string]$ArtifactPath = (Join-Path $PSScriptRoot '..\..\build\fakt-utils-2.4.8.jar'),
    [string]$OutputPath = '',
    [int]$IdleSeconds = 2,
    [switch]$KeepTemp
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Resolve-ExistingFile([string]$Path, [string]$Label) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        throw "$Label is required."
    }
    $resolved = [System.IO.Path]::GetFullPath($Path)
    if (-not [System.IO.File]::Exists($resolved)) {
        throw "$Label does not exist: $resolved"
    }
    return $resolved
}

function Write-JsonFile([string]$Path, [object]$Value) {
    $parent = Split-Path -Parent $Path
    if (-not [string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    $Value | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $Path -Encoding utf8
}

function Get-Sha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Get-Percentile([object[]]$Values, [double]$Percentile) {
    $numbers = @($Values | ForEach-Object { [double]$_ } | Sort-Object)
    if ($numbers.Count -eq 0 -or $Percentile -lt 0 -or $Percentile -gt 1) {
        throw 'Percentile requires a non-empty value list and a value between 0 and 1.'
    }
    $rank = [Math]::Max(1, [int][Math]::Ceiling($Percentile * $numbers.Count))
    return $numbers[$rank - 1]
}

function Get-MetricSummary([object[]]$Values) {
    $numbers = @($Values | ForEach-Object { [double]$_ })
    [ordered]@{
        median = Get-Percentile $numbers 0.5
        p95 = Get-Percentile $numbers 0.95
        max = Get-Percentile $numbers 1.0
    }
}

function Get-JavaExecutable() {
    if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        throw 'JAVA_HOME must point to JDK 25 for the performance harness.'
    }
    $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $jcmd = Join-Path $env:JAVA_HOME 'bin\jcmd.exe'
    if (-not (Test-Path -LiteralPath $java) -or -not (Test-Path -LiteralPath $jcmd)) {
        throw "JAVA_HOME does not contain the JDK 25 tools: $env:JAVA_HOME"
    }
    $releaseFile = Join-Path $env:JAVA_HOME 'release'
    if (-not (Test-Path -LiteralPath $releaseFile) -or
        (Get-Content -Raw -LiteralPath $releaseFile) -notmatch 'JAVA_VERSION="25\.') {
        throw "The performance harness requires JDK 25: $env:JAVA_HOME"
    }
    return $java
}

function Get-ProcessSnapshot() {
    @(Get-CimInstance Win32_Process -ErrorAction SilentlyContinue |
        Where-Object { $_.ProcessId -gt 0 } |
        ForEach-Object {
            [pscustomobject]@{
                ProcessId = [int]$_.ProcessId
                ParentProcessId = [int]$_.ParentProcessId
                Name = [string]$_.Name
                CommandLine = [string]$_.CommandLine
                CreationFileTimeUtc = if ($null -eq $_.CreationDate) {
                    [long]0
                } else { [long]$_.CreationDate.ToFileTimeUtc() }
                WorkingSetBytes = [long]$_.WorkingSetSize
                PrivateBytes = [long]$_.PrivatePageCount
            }
        })
}

function Update-TrackedProcesses([System.Collections.Generic.HashSet[int]]$Tracked,
    [object[]]$Snapshot) {
    $changed = $true
    while ($changed) {
        $changed = $false
        foreach ($process in $Snapshot) {
            if (($Tracked.Contains([int]$process.ParentProcessId) -and $Tracked.Add([int]$process.ProcessId))) {
                $changed = $true
            }
        }
    }
}

function Get-AggregateProcessSample([System.Collections.Generic.HashSet[int]]$Tracked,
    [object[]]$Snapshot) {
    $known = @($Snapshot | Where-Object { $Tracked.Contains([int]$_.ProcessId) })
    if ($known.Count -eq 0) {
        return [pscustomobject]@{
            processIds = @()
            workingSetBytes = [long]0
            privateBytes = [long]0
        }
    }
    [pscustomobject]@{
        processIds = @($known | ForEach-Object { [int]$_.ProcessId })
        workingSetBytes = [long](($known | Measure-Object -Property WorkingSetBytes -Sum).Sum)
        privateBytes = [long](($known | Measure-Object -Property PrivateBytes -Sum).Sum)
    }
}

function Request-BoundedGc([string]$Jcmd, [System.Collections.Generic.HashSet[int]]$Tracked,
    [object[]]$Snapshot) {
    $targets = @($Snapshot | Where-Object {
        $Tracked.Contains([int]$_.ProcessId) -and
        $_.CommandLine -match 'peppolutils\.native\.ready=true'
    } | ForEach-Object { [int]$_.ProcessId })
    $requested = 0
    foreach ($targetPid in $targets) {
        try {
            $null = & $Jcmd $targetPid 'GC.run' 2>$null
            if ($LASTEXITCODE -eq 0) {
                $requested++
            }
        } catch {
            # A process may have exited or have attach disabled; record unavailable.
        }
    }
    return $requested -gt 0
}

function Test-ExpectedArtifactProcess([object]$ProcessInfo, [string]$ExpectedArtifact,
    [long]$ExpectedCreationFileTimeUtc = 0) {
    if ([string]::IsNullOrWhiteSpace($ExpectedArtifact)) {
        return $true
    }
    return $null -ne $ProcessInfo -and
        -not [string]::IsNullOrWhiteSpace([string]$ProcessInfo.CommandLine) -and
        ([string]$ProcessInfo.CommandLine).IndexOf(
            $ExpectedArtifact, [StringComparison]::OrdinalIgnoreCase) -ge 0 -and
        ($ExpectedCreationFileTimeUtc -eq 0 -or
            [long]$ProcessInfo.CreationDate.ToFileTimeUtc() -eq $ExpectedCreationFileTimeUtc)
}

function Stop-ExactProcessTree([System.Collections.Generic.HashSet[int]]$Tracked,
    [string]$ExpectedArtifact = '', [hashtable]$ExpectedCreationTimes = @{}) {
    $ids = @($Tracked | Sort-Object -Descending)
    foreach ($id in $ids) {
        try {
            $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $id" -ErrorAction SilentlyContinue
            $process = Get-Process -Id $id -ErrorAction SilentlyContinue
            $expectedCreation = if ($ExpectedCreationTimes.ContainsKey($id)) {
                [long]$ExpectedCreationTimes[$id]
            } else { 0 }
            if ($null -ne $process -and
                (Test-ExpectedArtifactProcess $processInfo $ExpectedArtifact $expectedCreation)) {
                Stop-Process -Id $id -Force -ErrorAction SilentlyContinue
            }
        } catch {
            # The process may already have exited. The tracked PID is exact.
        }
    }
    Start-Sleep -Milliseconds 300
    $leaked = @()
    foreach ($id in $ids) {
        $processInfo = Get-CimInstance Win32_Process -Filter "ProcessId = $id" -ErrorAction SilentlyContinue
        $expectedCreation = if ($ExpectedCreationTimes.ContainsKey($id)) {
            [long]$ExpectedCreationTimes[$id]
        } else { 0 }
        if ($null -ne $processInfo -and
            (Test-ExpectedArtifactProcess $processInfo $ExpectedArtifact $expectedCreation)) {
            $leaked += $id
        }
    }
    return $leaked
}

function Invoke-Probe([string]$Java, [string]$ClassPath, [string]$Root,
    [string]$Scenario, [string[]]$JvmArguments = @()) {
    $arguments = @($JvmArguments) + @('-cp', $ClassPath,
        'com.facturxutils.desktop.PerformanceProbe', '--command', 'probe',
        '--scenario', $Scenario, '--fixture-root', $Root)
    $lines = @(& $Java @arguments 2>$null)
    $line = $lines | Where-Object { $_ -match '^\s*\{' } | Select-Object -Last 1
    if ([string]::IsNullOrWhiteSpace($line)) {
        throw "Performance probe produced no JSON for scenario $Scenario."
    }
    $result = $line | ConvertFrom-Json
    if ($result.status -eq 'deferred') {
        return $result
    }
    if ($result.status -ne 'ok') {
        throw "Performance probe failed for scenario $Scenario ($($result.errorClass))."
    }
    return $result
}

function Invoke-LauncherSample([string]$Java, [string]$Artifact, [int]$IdleSeconds,
    [string]$TempRoot) {
    $stdout = Join-Path $TempRoot 'launcher.stdout.log'
    $stderr = Join-Path $TempRoot 'launcher.stderr.log'
    $tracked = [System.Collections.Generic.HashSet[int]]::new()
    $startedAt = [DateTimeOffset]::UtcNow
    $launcher = Start-Process -FilePath $Java -WorkingDirectory (Get-Location).Path `
        -ArgumentList @('-jar', $Artifact) -RedirectStandardOutput $stdout `
        -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
    [void]$tracked.Add($launcher.Id)
    $samples = [System.Collections.Generic.List[object]]::new()
    $postGcSamples = [System.Collections.Generic.List[object]]::new()
    $nativeReadyAt = $null
    $uiReadyAt = $null
    $reportedChildCreationTimes = @{}
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds(20)
    while ([DateTimeOffset]::UtcNow -lt $deadline) {
        $reportedIds = @()
        if (Test-Path -LiteralPath $stdout) {
            foreach ($match in @(Select-String -LiteralPath $stdout `
                    -Pattern '^PEPPOL_UTILS_CHILD_PID=(\d+)$' -AllMatches)) {
                foreach ($value in $match.Matches) {
                    $reportedIds += [int]$value.Groups[1].Value
                }
            }
        }
        $snapshot = Get-ProcessSnapshot
        foreach ($reportedId in $reportedIds) {
            $reportedProcess = $snapshot | Where-Object {
                $_.ProcessId -eq $reportedId -and
                $_.CommandLine -match 'peppolutils\.native\.ready=true' -and
                (Test-ExpectedArtifactProcess $_ $Artifact)
            } | Select-Object -First 1
            if ($null -ne $reportedProcess) {
                [void]$tracked.Add($reportedId)
                if (-not $reportedChildCreationTimes.ContainsKey($reportedId)) {
                    $reportedChildCreationTimes[$reportedId] =
                        [long]$reportedProcess.CreationFileTimeUtc
                }
            }
        }
        Update-TrackedProcesses $tracked $snapshot
        $samples.Add((Get-AggregateProcessSample $tracked $snapshot))
        $known = @($snapshot | Where-Object { $tracked.Contains([int]$_.ProcessId) })
        if ($null -eq $nativeReadyAt -and ($known | Where-Object {
                $_.CommandLine -match 'peppolutils\.native\.ready=true'
            })) {
            $nativeReadyAt = [DateTimeOffset]::UtcNow
        }
        if ($null -eq $uiReadyAt -and (Test-Path -LiteralPath $stdout) -and
            (Select-String -LiteralPath $stdout -SimpleMatch 'PEPPOL_UTILS_UI_READY' -Quiet)) {
            $uiReadyAt = [DateTimeOffset]::UtcNow
            break
        }
        if ((-not (Get-Process -Id $launcher.Id -ErrorAction SilentlyContinue) -and $tracked.Count -eq 1)) {
            break
        }
        Start-Sleep -Milliseconds 100
    }
    $nativeReadyMs = if ($null -ne $nativeReadyAt) {
        ($nativeReadyAt - $startedAt).TotalMilliseconds
    } else {
        $null
    }
    $uiReadyMs = if ($null -ne $uiReadyAt) {
        ($uiReadyAt - $startedAt).TotalMilliseconds
    } else {
        $null
    }

    $postGcRequested = $false
    if ($null -ne $uiReadyAt) {
        $postGcRequested = Request-BoundedGc (Join-Path $env:JAVA_HOME 'bin\jcmd.exe') `
            $tracked (Get-ProcessSnapshot)
    }

    $idleDeadline = [DateTimeOffset]::UtcNow.AddSeconds([Math]::Max(0, $IdleSeconds))
    do {
        $snapshot = Get-ProcessSnapshot
        Update-TrackedProcesses $tracked $snapshot
        $samples.Add((Get-AggregateProcessSample $tracked $snapshot))
        Start-Sleep -Milliseconds 250
    } while ([DateTimeOffset]::UtcNow -lt $idleDeadline)

    if ($postGcRequested) {
        for ($index = 0; $index -lt 3; $index++) {
            $snapshot = Get-ProcessSnapshot
            Update-TrackedProcesses $tracked $snapshot
            $postGcSamples.Add((Get-AggregateProcessSample $tracked $snapshot))
            Start-Sleep -Milliseconds 250
        }
    }

    $snapshot = Get-ProcessSnapshot
    Update-TrackedProcesses $tracked $snapshot
    $peakWorkingSet = [long](($samples | Measure-Object -Property workingSetBytes -Maximum).Maximum)
    $peakPrivate = [long](($samples | Measure-Object -Property privateBytes -Maximum).Maximum)
    $postGcPeakWorkingSet = if ($postGcSamples.Count -gt 0) {
        [long](($postGcSamples | Measure-Object -Property workingSetBytes -Maximum).Maximum)
    } else { 0 }
    $postGcPeakPrivate = if ($postGcSamples.Count -gt 0) {
        [long](($postGcSamples | Measure-Object -Property privateBytes -Maximum).Maximum)
    } else { 0 }
    $leaked = Stop-ExactProcessTree $tracked $Artifact $reportedChildCreationTimes
    [pscustomobject]@{
        status = if ($null -ne $uiReadyAt) { 'ok' } elseif ($null -ne $nativeReadyAt) {
            'no-ui-ready-signal'
        } else { 'no-native-ready-child' }
        # Kept for schema-v1 baseline compatibility; this is the launcher/native handoff metric.
        startupMs = $nativeReadyMs
        nativeReadyMs = $nativeReadyMs
        uiReadyMs = $uiReadyMs
        nativeReady = ($null -ne $nativeReadyAt)
        uiReady = ($null -ne $uiReadyAt)
        sampleCount = $samples.Count
        peakWorkingSetBytes = $peakWorkingSet
        peakPrivateBytes = $peakPrivate
        postGcRequested = $postGcRequested
        postGcSampleCount = $postGcSamples.Count
        postGcPeakWorkingSetBytes = $postGcPeakWorkingSet
        postGcPeakPrivateBytes = $postGcPeakPrivate
        processIds = @($tracked | Sort-Object)
        leakedProcessIds = @($leaked)
    }
}

function Invoke-LauncherSamples([string]$Java, [string]$Artifact, [int]$IdleSeconds,
    [string]$TempRoot, [int]$PilotCount, [int]$MeasuredCount) {
    $pilots = [System.Collections.Generic.List[object]]::new()
    $measured = [System.Collections.Generic.List[object]]::new()
    for ($index = 0; $index -lt $PilotCount; $index++) {
        $pilots.Add((Invoke-LauncherSample $Java $Artifact $IdleSeconds $TempRoot))
    }
    for ($index = 0; $index -lt $MeasuredCount; $index++) {
        $measured.Add((Invoke-LauncherSample $Java $Artifact $IdleSeconds $TempRoot))
    }
    $nativeReady = @($measured | Where-Object { $null -ne $_.nativeReadyMs } |
        ForEach-Object { $_.nativeReadyMs })
    $uiReady = @($measured | Where-Object { $null -ne $_.uiReadyMs } |
        ForEach-Object { $_.uiReadyMs })
    $working = @($measured | ForEach-Object { $_.peakWorkingSetBytes })
    $private = @($measured | ForEach-Object { $_.peakPrivateBytes })
    $postWorking = @($measured | Where-Object { $_.postGcSampleCount -gt 0 } |
        ForEach-Object { $_.postGcPeakWorkingSetBytes })
    $postPrivate = @($measured | Where-Object { $_.postGcSampleCount -gt 0 } |
        ForEach-Object { $_.postGcPeakPrivateBytes })
    [ordered]@{
        status = if (@($measured | Where-Object { $_.status -ne 'ok' }).Count -eq 0) { 'ok' } else { 'partial' }
        semantics = 'each sample is a separate JVM launch; OS cache was not cleared'
        pilotCount = $pilots.Count
        measuredSampleCount = $measured.Count
        nativeReadyCount = @($measured | Where-Object { $_.nativeReady }).Count
        uiReadyCount = @($measured | Where-Object { $_.uiReady }).Count
        # Kept for schema-v1 baseline compatibility; prefer the explicit metrics below.
        startupMs = if ($nativeReady.Count -gt 0) { Get-MetricSummary $nativeReady } else { $null }
        nativeReadyMs = if ($nativeReady.Count -gt 0) { Get-MetricSummary $nativeReady } else { $null }
        uiReadyMs = if ($uiReady.Count -gt 0) { Get-MetricSummary $uiReady } else { $null }
        peakWorkingSetBytes = Get-MetricSummary $working
        peakPrivateBytes = Get-MetricSummary $private
        postGc = [ordered]@{
            requestedCount = @($measured | Where-Object { $_.postGcRequested }).Count
            sampleCount = [long](($measured | ForEach-Object { $_.postGcSampleCount } |
                Measure-Object -Sum).Sum)
            peakWorkingSetBytes = if ($postWorking.Count -gt 0) { Get-MetricSummary $postWorking } else { $null }
            peakPrivateBytes = if ($postPrivate.Count -gt 0) { Get-MetricSummary $postPrivate } else { $null }
        }
        cleanSampleCount = @($measured | Where-Object { $_.leakedProcessIds.Count -eq 0 }).Count
        pilotSamples = @($pilots)
        measuredSamples = @($measured)
    }
}

function Invoke-WorkerSample([string]$Java, [string]$ClassPath, [string]$Root,
    [string]$TempRoot) {
    $suffix = [Guid]::NewGuid().ToString('N')
    $stdout = Join-Path $TempRoot ("worker-$suffix.stdout.log")
    $stderr = Join-Path $TempRoot ("worker-$suffix.stderr.log")
    $tracked = [System.Collections.Generic.HashSet[int]]::new()
    $startedAt = [DateTimeOffset]::UtcNow
    $process = Start-Process -FilePath $Java -WorkingDirectory (Get-Location).Path `
        -ArgumentList @('-cp', $ClassPath, 'com.facturxutils.desktop.PerformanceProbe',
            '--command', 'probe', '--scenario', 'worker-lifecycle', '--fixture-root', $Root) `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
    [void]$tracked.Add($process.Id)
    $childStartedAt = $null
    $samples = [System.Collections.Generic.List[object]]::new()
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds(120)
    while ([DateTimeOffset]::UtcNow -lt $deadline) {
        $snapshot = Get-ProcessSnapshot
        Update-TrackedProcesses $tracked $snapshot
        $samples.Add((Get-AggregateProcessSample $tracked $snapshot))
        if ($null -eq $childStartedAt -and $tracked.Count -gt 1) {
            $childStartedAt = [DateTimeOffset]::UtcNow
        }
        if (-not (Get-Process -Id $process.Id -ErrorAction SilentlyContinue)) {
            break
        }
        Start-Sleep -Milliseconds 100
    }
    if (Get-Process -Id $process.Id -ErrorAction SilentlyContinue) {
        Stop-ExactProcessTree $tracked | Out-Null
    }
    $lines = if (Test-Path -LiteralPath $stdout) {
        @(Get-Content -LiteralPath $stdout)
    } else { @() }
    $line = $lines | Where-Object { $_ -match '^\s*\{' } | Select-Object -Last 1
    $probe = if ([string]::IsNullOrWhiteSpace($line)) {
        [pscustomobject]@{ status = 'error'; errorClass = 'NoProbeJson' }
    } else { $line | ConvertFrom-Json }
    $peakWorking = [long](($samples | Measure-Object -Property workingSetBytes -Maximum).Maximum)
    $peakPrivate = [long](($samples | Measure-Object -Property privateBytes -Maximum).Maximum)
    $processExited = $null -eq (Get-Process -Id $process.Id -ErrorAction SilentlyContinue)
    $leaked = Stop-ExactProcessTree $tracked
    [pscustomobject]@{
        status = [string]$probe.status
        childObserved = ($tracked.Count -gt 1)
        processExitObserved = $processExited
        childStartupMs = if ($null -ne $childStartedAt) {
            ($childStartedAt - $startedAt).TotalMilliseconds
        } else { $null }
        parentElapsedMs = ([DateTimeOffset]::UtcNow - $startedAt).TotalMilliseconds
        peakWorkingSetBytes = $peakWorking
        peakPrivateBytes = $peakPrivate
        leakedProcessIds = @($leaked)
        processIds = @($tracked | Sort-Object)
        probe = $probe
    }
}

function Invoke-WorkerSamples([string]$Java, [string]$ClassPath, [string]$Root,
    [string]$TempRoot, [int]$PilotCount, [int]$MeasuredCount) {
    $pilots = [System.Collections.Generic.List[object]]::new()
    $measured = [System.Collections.Generic.List[object]]::new()
    for ($index = 0; $index -lt $PilotCount; $index++) {
        $sample = Invoke-WorkerSample $Java $ClassPath $Root $TempRoot
        $pilots.Add($sample)
        if ($sample.status -eq 'deferred') { break }
    }
    if (@($pilots | Where-Object { $_.status -eq 'deferred' }).Count -eq 0) {
        for ($index = 0; $index -lt $MeasuredCount; $index++) {
            $measured.Add((Invoke-WorkerSample $Java $ClassPath $Root $TempRoot))
        }
    }
    $all = @($measured | Where-Object { $_.status -eq 'ok' })
    [ordered]@{
        status = if (@($pilots | Where-Object { $_.status -eq 'deferred' }).Count -gt 0) {
            'deferred'
        } elseif (@($measured | Where-Object { $_.status -ne 'ok' }).Count -gt 0) {
            'partial'
        } else { 'ok' }
        semantics = 'worker lifecycle measured in a separate probe JVM; no OS cache clearing'
        pilotCount = $pilots.Count
        measuredSampleCount = $measured.Count
        childObservedCount = @($all | Where-Object { $_.childObserved }).Count
        processExitObservedCount = @($all | Where-Object { $_.processExitObserved }).Count
        childStartupMs = if (@($all | Where-Object { $null -ne $_.childStartupMs }).Count -gt 0) {
            Get-MetricSummary @($all | Where-Object { $null -ne $_.childStartupMs } |
                ForEach-Object { $_.childStartupMs })
        } else { $null }
        parentElapsedMs = if ($all.Count -gt 0) {
            Get-MetricSummary @($all | ForEach-Object { $_.parentElapsedMs })
        } else { $null }
        peakWorkingSetBytes = if ($all.Count -gt 0) {
            Get-MetricSummary @($all | ForEach-Object { $_.peakWorkingSetBytes })
        } else { $null }
        peakPrivateBytes = if ($all.Count -gt 0) {
            Get-MetricSummary @($all | ForEach-Object { $_.peakPrivateBytes })
        } else { $null }
        cleanSampleCount = @($all | Where-Object { $_.leakedProcessIds.Count -eq 0 }).Count
        functionalFailureCount = @($all | Where-Object {
            $probeProperty = $_.PSObject.Properties['probe']
            if ($null -eq $probeProperty -or $null -eq $probeProperty.Value) {
                $false
            } else {
                $detailsProperty = $probeProperty.Value.PSObject.Properties['details']
                if ($null -eq $detailsProperty -or $null -eq $detailsProperty.Value) {
                    $false
                } else {
                    $failureProperty = $detailsProperty.Value.PSObject.Properties['functionalFailure']
                    $null -ne $failureProperty -and [bool]$failureProperty.Value
                }
            }
        }).Count
        pilotSamples = @($pilots)
        measuredSamples = @($measured)
    }
}

function Summarize-ProbeSamples([object[]]$PilotSamples, [object[]]$MeasuredSamples,
    [string]$Scenario) {
    $measured = @($MeasuredSamples | Where-Object { $_.status -eq 'ok' })
    if ($measured.Count -eq 0) {
        $deferred = @($MeasuredSamples + $PilotSamples | Where-Object { $_.status -eq 'deferred' } |
            Select-Object -First 1)
        return [ordered]@{
            scenario = $Scenario
            status = if ($deferred.Count -gt 0) { 'deferred' } else { 'error' }
            pilotCount = @($PilotSamples).Count
            measuredSampleCount = 0
            deferredReason = if ($deferred.Count -gt 0) { [string]$deferred[0].reason } else { $null }
        }
    }
    $elapsed = @($measured | ForEach-Object { $_.elapsedMs })
    $heap = @($measured | ForEach-Object {
        [long]$_.heapUsedAfterBytes - [long]$_.heapUsedBeforeBytes
    })
    $classes = @($measured | ForEach-Object { $_.classDelta })
    [ordered]@{
        scenario = $Scenario
        status = 'ok'
        semantics = 'separate JVM samples; pilot samples excluded from measured percentiles; OS cache was not cleared'
        pilotCount = @($PilotSamples).Count
        measuredSampleCount = $measured.Count
        elapsedMs = Get-MetricSummary $elapsed
        retainedHeapDeltaBytes = Get-MetricSummary $heap
        classDelta = Get-MetricSummary $classes
        # Legacy scalar aliases keep Quick comparisons readable while Full
        # consumers use the explicit median/p95/max objects above.
        elapsedMsMedian = Get-Percentile $elapsed 0.5
        elapsedMsP95 = Get-Percentile $elapsed 0.95
        elapsedMsMax = Get-Percentile $elapsed 1.0
        heapDeltaBytes = Get-Percentile $heap 0.5
        classDeltaMedian = Get-Percentile $classes 0.5
        correctnessTokens = @($measured | ForEach-Object { $_.correctnessToken })
        details = $measured[0].details
        pilotSamples = @($PilotSamples | ForEach-Object {
            [ordered]@{ status = $_.status; elapsedMs = $_.elapsedMs }
        })
        measuredSamples = @($measured | ForEach-Object {
            [ordered]@{
                elapsedMs = $_.elapsedMs
                heapDeltaBytes = ([long]$_.heapUsedAfterBytes - [long]$_.heapUsedBeforeBytes)
                classDelta = $_.classDelta
                correctnessToken = $_.correctnessToken
            }
        })
    }
}

$artifact = $null
$tempRoot = $null
$output = if ([string]::IsNullOrWhiteSpace($OutputPath)) {
    Join-Path (Join-Path $PSScriptRoot '..\..\build\performance') `
        ("performance-{0}.json" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
} else {
    [System.IO.Path]::GetFullPath($OutputPath)
}
$result = $null

try {
    $artifact = Resolve-ExistingFile $ArtifactPath 'ArtifactPath'
    if ([System.IO.Path]::GetExtension($artifact).ToLowerInvariant() -ne '.jar') {
        throw 'ArtifactPath must point to a JAR.'
    }
    $java = Get-JavaExecutable
    $fullMode = $Mode -eq 'Full'
    $pilotCount = if ($fullMode) { 2 } else { 0 }
    $measuredCount = if ($fullMode) { 7 } else { 1 }
    $tempName = 'peppol-utils-performance-' + [Guid]::NewGuid().ToString('N')
    $tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) $tempName
    New-Item -ItemType Directory -Path $tempRoot | Out-Null
    $cpFile = Join-Path $tempRoot 'dependency-classpath.txt'

    Push-Location (Join-Path $PSScriptRoot '..\..')
    try {
        & .\mvnw.cmd -q -pl facturx-desktop -am test-compile dependency:build-classpath `
            '-Dmdep.includeScope=test' "-Dmdep.outputFile=$cpFile"
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $cpFile)) {
            throw 'Maven test-scope probe compilation/classpath generation failed.'
        }
        $dependencyClassPath = (Get-Content -Raw -LiteralPath $cpFile).Trim()
        $desktopClasses = Join-Path (Get-Location) 'facturx-desktop\target\classes'
        $desktopTestClasses = Join-Path (Get-Location) 'facturx-desktop\target\test-classes'
        # Fixture creation intentionally uses the normal dependency graph. The
        # release artifact has fewer PDFBox methods after shrinking. It is
        # used for the operation probes after the fixture is already on disk.
        $fixtureClassPath = "$desktopTestClasses;$desktopClasses;$dependencyClassPath"
        $probeClassPath = "$artifact;$desktopTestClasses;$dependencyClassPath"
        $fixtureRoot = Join-Path $tempRoot 'fixtures'
        $preparedLines = @(& $java -cp $fixtureClassPath com.facturxutils.desktop.PerformanceProbe `
            --command prepare --fixture-root $fixtureRoot 2>$null)
        $preparedLine = $preparedLines | Where-Object { $_ -match '^\s*\{' } | Select-Object -Last 1
        if ([string]::IsNullOrWhiteSpace($preparedLine)) {
            throw 'Performance fixture preparation produced no JSON.'
        }
        $prepared = $preparedLine | ConvertFrom-Json
        if ($prepared.status -ne 'ok' -or $prepared.correctnessToken -ne 'synthetic-peppol-utils-performance-v1') {
            throw 'Performance fixture preparation failed its correctness contract.'
        }

        $scenarioNames = @('service-construction', 'xml-analysis-cii', 'xml-analysis-ubl',
            'xml-validation', 'pdf-open')
        $scenarios = foreach ($scenario in $scenarioNames) {
            $pilots = [System.Collections.Generic.List[object]]::new()
            $measured = [System.Collections.Generic.List[object]]::new()
            for ($index = 0; $index -lt $pilotCount; $index++) {
                $pilots.Add((Invoke-Probe $java $probeClassPath $fixtureRoot $scenario))
            }
            for ($index = 0; $index -lt $measuredCount; $index++) {
                $measured.Add((Invoke-Probe $java $probeClassPath $fixtureRoot $scenario))
            }
            Summarize-ProbeSamples @($pilots) @($measured) $scenario
        }

        $launcher = if ($fullMode) {
            Invoke-LauncherSamples $java $artifact $IdleSeconds $tempRoot $pilotCount $measuredCount
        } else {
            Invoke-LauncherSamples $java $artifact $IdleSeconds $tempRoot 0 1
        }
        $worker = $null
        if ($fullMode) {
            $worker = Invoke-WorkerSamples $java $probeClassPath $fixtureRoot $tempRoot $pilotCount $measuredCount
        }
        $partialNotes = [System.Collections.Generic.List[string]]::new()
        $deferred = [System.Collections.Generic.List[string]]::new()
        $machine = Get-CimInstance Win32_ComputerSystem -ErrorAction SilentlyContinue
        $os = Get-CimInstance Win32_OperatingSystem -ErrorAction SilentlyContinue
        $launcherLeaks = @($launcher.pilotSamples + $launcher.measuredSamples |
            ForEach-Object { $_.leakedProcessIds })
        $workerLeaks = @()
        if ($null -ne $worker) {
            $workerLeaks = @($worker.pilotSamples + $worker.measuredSamples |
                ForEach-Object { $_.leakedProcessIds })
        }
        $allLeaks = @($launcherLeaks + $workerLeaks | Sort-Object -Unique)
        if (-not $fullMode) {
            $deferred.Add('Full repeated samples and worker lifecycle')
        } else {
            if ($null -ne $worker -and $worker.status -eq 'deferred') {
                $deferred.Add('worker lifecycle (worker API/artifact unavailable)')
            }
            if ($null -ne $worker -and $worker.status -eq 'partial') {
                $partialNotes.Add('worker lifecycle had incomplete or failed samples')
            }
            if ($launcher.status -ne 'ok') {
                $partialNotes.Add("launcher/native-ready lifecycle status: $($launcher.status)")
            }
            foreach ($scenarioResult in @($scenarios | Where-Object { $_.status -eq 'deferred' })) {
                $deferred.Add("operation probe deferred: $($scenarioResult.scenario)")
            }
        }
        $result = [ordered]@{
            schemaVersion = 1
            harness = 'peppol-utils-performance'
            mode = $Mode
            status = if ($Mode -eq 'Diagnostic') { 'scaffolded' } elseif ($Mode -eq 'Quick') {
                'ok'
            } elseif ($deferred.Count -gt 0 -or $partialNotes.Count -gt 0) { 'partial' } else { 'ok' }
            generatedAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
            artifact = [ordered]@{
                path = $artifact
                fileName = [System.IO.Path]::GetFileName($artifact)
                sizeBytes = (Get-Item -LiteralPath $artifact).Length
                sha256 = Get-Sha256 $artifact
            }
            host = [ordered]@{
                computerName = $env:COMPUTERNAME
                os = [string]$os.Caption
                osVersion = [string]$os.Version
                processorCount = [Environment]::ProcessorCount
                totalMemoryBytes = [long]$machine.TotalPhysicalMemory
                javaHome = $env:JAVA_HOME
                javaVersion = ((Get-Content -Raw -LiteralPath (Join-Path $env:JAVA_HOME 'release')).Trim())
            }
            fixture = [ordered]@{
                correctnessToken = [string]$prepared.correctnessToken
                fixtureDigest = [string]$prepared.fixtureDigest
                synthetic = $true
            }
            scenarios = @($scenarios)
            launcher = $launcher
            worker = $worker
            fullMode = [ordered]@{
                status = if ($Mode -eq 'Quick') { 'not-requested' } elseif ($Mode -eq 'Diagnostic') {
                    'scaffolded'
                } elseif ($deferred.Count -gt 0 -or $partialNotes.Count -gt 0) {
                    'partial'
                } else { 'implemented' }
                implemented = if ($Mode -ne 'Full') { @('single-sample safety probes') } else {
                    @('2 pilot + 7 measured separate-JVM operation samples',
                        '2 pilot + 7 measured launcher/native-ready samples',
                        'post-GC launcher idle samples', 'worker lifecycle when available')
                }
                deferred = @($deferred + @('low-end hardware matrix', 'JFR/NMT diagnostic capture'))
                partial = @($partialNotes)
                coldSemantics = 'Separate JVM launches; no claim that OS file/page caches were cleared.'
            }
            cleanup = [ordered]@{
                tempRoot = if ($KeepTemp) { $tempRoot } else { $null }
                tempRemoved = (-not $KeepTemp.IsPresent)
                leakedProcessIds = $allLeaks
            }
        }
    } finally {
        Pop-Location
    }
} catch {
    $result = [ordered]@{
        schemaVersion = 1
        harness = 'peppol-utils-performance'
        mode = $Mode
        status = 'error'
        errorClass = $_.Exception.GetType().Name
        error = $_.Exception.Message
    }
} finally {
    if ((-not $KeepTemp -and $null -ne $tempRoot -and
        $tempRoot -like (([System.IO.Path]::GetTempPath().TrimEnd('\')) + '\peppol-utils-performance-*'))) {
        if (Test-Path -LiteralPath $tempRoot) {
            Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
        }
        if ($null -ne $result -and $result.Contains('cleanup')) {
            $result.cleanup.tempRemoved = -not (Test-Path -LiteralPath $tempRoot)
            $result.cleanup.tempRoot = $null
        }
    }
    Write-JsonFile $output $result
}

Write-Output (Get-Content -Raw -LiteralPath $output)
if ($result.status -eq 'error') {
    exit 1
}

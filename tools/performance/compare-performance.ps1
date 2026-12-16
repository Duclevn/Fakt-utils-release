[CmdletBinding()]
param(
    [string]$BaselinePath = '',
    [string]$CandidatePath = '',
    [string]$OutputPath = '',
    [switch]$SelfTest
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$MiB = 1024 * 1024

function Read-PerformanceJson([string]$Path) {
    if ([string]::IsNullOrWhiteSpace($Path) -or -not (Test-Path -LiteralPath $Path)) {
        throw "Performance JSON does not exist: $Path"
    }
    $value = Get-Content -Raw -LiteralPath $Path | ConvertFrom-Json
    if ($value.schemaVersion -ne 1 -or $value.harness -ne 'peppol-utils-performance') {
        throw "Unsupported performance JSON schema: $Path"
    }
    if ($value.status -ne 'ok') {
        throw "Performance run is not complete: $Path (status=$($value.status))"
    }
    return $value
}

function Compare-Metric([string]$Name, [double]$Baseline, [double]$Candidate, [double]$AbsoluteThreshold) {
    $delta = $Candidate - $Baseline
    $relative = if ([Math]::Abs($Baseline) -gt 0) {
        [Math]::Abs($delta) / [Math]::Abs($Baseline)
    } else {
        0.0
    }
    [pscustomobject]@{
        metric = $Name
        baseline = $Baseline
        candidate = $Candidate
        delta = $delta
        relativeDelta = $relative
        absoluteThreshold = $AbsoluteThreshold
        regression = ($delta -gt $AbsoluteThreshold -and $relative -gt 0.15)
    }
}

function Get-MetricValue($Object, [string]$Name, [string]$Context) {
    if ($null -eq $Object) {
        throw "Missing metric object $Context.$Name."
    }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property -or $null -eq $property.Value) {
        throw "Missing metric $Context.$Name."
    }
    $value = $property.Value
    $median = $value.PSObject.Properties['median']
    if ($null -ne $median) {
        $value = $median.Value
    }
    if ($null -eq $value -or [string]::IsNullOrWhiteSpace([string]$value)) {
        throw "Missing metric $Context.$Name."
    }
    try {
        $number = [double]$value
    } catch {
        throw "Metric $Context.$Name is not numeric."
    }
    if ([double]::IsNaN($number) -or [double]::IsInfinity($number)) {
        throw "Metric $Context.$Name is not finite."
    }
    return $number
}

function Get-OptionalMetricValue($Object, [string]$Name, [string]$Context) {
    if ($null -eq $Object) {
        return $null
    }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property -or $null -eq $property.Value) {
        return $null
    }
    return Get-MetricValue $Object $Name $Context
}

function Get-PropertyOrThrow($Object, [string]$Name, [string]$Context) {
    if ($null -eq $Object) {
        throw "Missing object $Context."
    }
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property -or $null -eq $property.Value) {
        throw "Missing property $Context.$Name."
    }
    return $property.Value
}

function Assert-PerformanceRunComparable($Run, [string]$Label) {
    if ($null -eq $Run -or $Run.status -ne 'ok') {
        throw "$Label performance run is incomplete or failed (status=$($Run.status))."
    }
    $artifact = Get-PropertyOrThrow $Run 'artifact' $Label
    $shaProperty = $artifact.PSObject.Properties['sha256']
    if ($null -eq $shaProperty -or [string]$shaProperty.Value -notmatch '^[0-9a-fA-F]{64}$') {
        throw "$Label artifact SHA-256 is missing or invalid."
    }
    $scenarios = @(Get-PropertyOrThrow $Run 'scenarios' $Label)
    if ($scenarios.Count -eq 0) {
        throw "$Label has no measured scenarios."
    }
    $scenarioNames = [System.Collections.Generic.HashSet[string]]::new()
    foreach ($scenario in $scenarios) {
        $name = [string](Get-PropertyOrThrow $scenario 'scenario' "$Label scenario")
        if ([string]::IsNullOrWhiteSpace($name) -or -not $scenarioNames.Add($name)) {
            throw "$Label has a missing or duplicate scenario name."
        }
        if ([string]$scenario.status -ne 'ok') {
            throw "$Label scenario $name is incomplete (status=$($scenario.status))."
        }
        $count = [int](Get-PropertyOrThrow $scenario 'measuredSampleCount' "$Label scenario $name")
        if ($count -le 0) {
            throw "$Label scenario $name has no measured samples."
        }
        [void](Get-MetricValue $scenario 'elapsedMsMedian' "$Label scenario $name")
        [void](Get-MetricValue $scenario 'heapDeltaBytes' "$Label scenario $name")
        [void](Get-MetricValue $scenario 'classDeltaMedian' "$Label scenario $name")
    }

    $launcher = Get-PropertyOrThrow $Run 'launcher' $Label
    $launcherStatus = [string](Get-PropertyOrThrow $launcher 'status' "$Label launcher")
    if ($launcherStatus -notin @('ok', 'no-ui-ready-signal')) {
        throw "$Label launcher is incomplete (status=$launcherStatus)."
    }
    $launcherSamples = [int](Get-PropertyOrThrow $launcher 'measuredSampleCount' "$Label launcher")
    if ($launcherSamples -le 0) {
        throw "$Label launcher has no measured samples."
    }
    $nativeReadyCount = [int](Get-PropertyOrThrow $launcher 'nativeReadyCount' "$Label launcher")
    if ($nativeReadyCount -ne $launcherSamples) {
        throw "$Label launcher is missing native-ready coverage ($nativeReadyCount/$launcherSamples)."
    }
    if ([int](Get-PropertyOrThrow $launcher 'cleanSampleCount' "$Label launcher") -ne $launcherSamples) {
        throw "$Label launcher has leaked process samples."
    }
    [void](Get-MetricValue $launcher 'startupMs' "$Label launcher")
    [void](Get-MetricValue $launcher 'peakWorkingSetBytes' "$Label launcher")
    [void](Get-MetricValue $launcher 'peakPrivateBytes' "$Label launcher")
    $ui = Get-OptionalMetricValue $launcher 'uiReadyMs' "$Label launcher"
    $hasUi = $null -ne $ui

    foreach ($optionalName in @('worker')) {
        $property = $Run.PSObject.Properties[$optionalName]
        if ($null -eq $property -or $null -eq $property.Value) {
            continue
        }
        $optional = $property.Value
        if ([string]$optional.status -ne 'ok') {
            throw "$Label $optionalName coverage is incomplete (status=$($optional.status))."
        }
        $optionalCount = [int](Get-PropertyOrThrow $optional 'measuredSampleCount' "$Label $optionalName")
        if ($optionalCount -le 0) {
            throw "$Label $optionalName has no measured samples."
        }
        foreach ($metric in @('parentElapsedMs', 'peakWorkingSetBytes', 'peakPrivateBytes')) {
            if ($optionalName -eq 'worker' -or $metric -ne 'parentElapsedMs') {
                [void](Get-MetricValue $optional $metric "$Label $optionalName")
            }
        }
    }
    return [pscustomobject]@{ scenarioNames = $scenarioNames; hasUiReady = $hasUi }
}

function Compare-Performance($Baseline, $Candidate) {
    $baselineCoverage = Assert-PerformanceRunComparable $Baseline 'Baseline'
    $candidateCoverage = Assert-PerformanceRunComparable $Candidate 'Candidate'
    $baselineHost = [string]$Baseline.host.computerName
    $candidateHost = [string]$Candidate.host.computerName
    if ($baselineHost -ne $candidateHost) {
        throw "Baseline and candidate must run on the same host ($baselineHost vs $candidateHost)."
    }
    if (-not $baselineCoverage.scenarioNames.SetEquals($candidateCoverage.scenarioNames)) {
        throw 'Baseline and candidate scenario coverage is mismatched.'
    }
    if ($baselineCoverage.hasUiReady -ne $candidateCoverage.hasUiReady) {
        throw 'Baseline and candidate UI-ready coverage is mismatched.'
    }
    foreach ($optionalName in @('worker')) {
        $basePresent = $null -ne $Baseline.PSObject.Properties[$optionalName] -and
            $null -ne $Baseline.PSObject.Properties[$optionalName].Value
        $candidatePresent = $null -ne $Candidate.PSObject.Properties[$optionalName] -and
            $null -ne $Candidate.PSObject.Properties[$optionalName].Value
        if ($basePresent -ne $candidatePresent) {
            throw "Baseline and candidate $optionalName coverage is mismatched."
        }
    }
    $comparisons = [System.Collections.Generic.List[object]]::new()
    [void]$comparisons.Add((Compare-Metric 'launcher.nativeReadyMs' `
        (Get-MetricValue $Baseline.launcher 'startupMs' 'Baseline launcher') (Get-MetricValue $Candidate.launcher 'startupMs' 'Candidate launcher') 150))
    if ($baselineCoverage.hasUiReady) {
        [void]$comparisons.Add((Compare-Metric 'launcher.uiReadyMs' `
            (Get-MetricValue $Baseline.launcher 'uiReadyMs' 'Baseline launcher') (Get-MetricValue $Candidate.launcher 'uiReadyMs' 'Candidate launcher') 150))
    }
    [void]$comparisons.Add((Compare-Metric 'launcher.peakWorkingSetBytes' `
        (Get-MetricValue $Baseline.launcher 'peakWorkingSetBytes' 'Baseline launcher') (Get-MetricValue $Candidate.launcher 'peakWorkingSetBytes' 'Candidate launcher') (12 * $MiB)))
    [void]$comparisons.Add((Compare-Metric 'launcher.peakPrivateBytes' `
        (Get-MetricValue $Baseline.launcher 'peakPrivateBytes' 'Baseline launcher') (Get-MetricValue $Candidate.launcher 'peakPrivateBytes' 'Candidate launcher') (12 * $MiB)))

    $baselineScenarios = @{}
    foreach ($scenario in $Baseline.scenarios) { $baselineScenarios[[string]$scenario.scenario] = $scenario }
    foreach ($candidateScenario in $Candidate.scenarios) {
        $name = [string]$candidateScenario.scenario
        $baselineScenario = $baselineScenarios[$name]
        [void]$comparisons.Add((Compare-Metric "scenario.$name.elapsedMs" `
            (Get-MetricValue $baselineScenario 'elapsedMsMedian' "Baseline scenario $name") (Get-MetricValue $candidateScenario 'elapsedMsMedian' "Candidate scenario $name") 25))
        [void]$comparisons.Add((Compare-Metric "scenario.$name.retainedHeapBytes" `
            (Get-MetricValue $baselineScenario 'heapDeltaBytes' "Baseline scenario $name") (Get-MetricValue $candidateScenario 'heapDeltaBytes' "Candidate scenario $name") (8 * $MiB)))
        $baseClasses = Get-MetricValue $baselineScenario 'classDeltaMedian' "Baseline scenario $name"
        $candidateClasses = Get-MetricValue $candidateScenario 'classDeltaMedian' "Candidate scenario $name"
        [void]$comparisons.Add((Compare-Metric "scenario.$name.classDelta" $baseClasses $candidateClasses 250))
    }
    $baseWorker = $Baseline.PSObject.Properties['worker']
    $candidateWorker = $Candidate.PSObject.Properties['worker']
    if (($null -ne $baseWorker -and $null -ne $candidateWorker -and $null -ne $baseWorker.Value -and $null -ne $candidateWorker.Value)) {
        [void]$comparisons.Add((Compare-Metric 'worker.parentElapsedMs' `
            (Get-MetricValue $baseWorker.Value 'parentElapsedMs' 'Baseline worker') (Get-MetricValue $candidateWorker.Value 'parentElapsedMs' 'Candidate worker') 25))
        [void]$comparisons.Add((Compare-Metric 'worker.peakWorkingSetBytes' `
            (Get-MetricValue $baseWorker.Value 'peakWorkingSetBytes' 'Baseline worker') (Get-MetricValue $candidateWorker.Value 'peakWorkingSetBytes' 'Candidate worker') (12 * $MiB)))
        [void]$comparisons.Add((Compare-Metric 'worker.peakPrivateBytes' `
            (Get-MetricValue $baseWorker.Value 'peakPrivateBytes' 'Baseline worker') (Get-MetricValue $candidateWorker.Value 'peakPrivateBytes' 'Candidate worker') (12 * $MiB)))
    }
    $regressions = @($comparisons | Where-Object { $_.regression })
    [ordered]@{
        schemaVersion = 1
        harness = 'peppol-utils-performance-compare'
        status = if ($regressions.Count -gt 0) { 'regression' } else { 'ok' }
        sameHost = $true
        baselineArtifactSha256 = [string]$Baseline.artifact.sha256
        candidateArtifactSha256 = [string]$Candidate.artifact.sha256
        thresholds = [ordered]@{
            relative = 0.15
            nativeReadyMs = 150
            uiReadyMs = 150
            operationMs = 25
            workingSetBytes = 12 * $MiB
            privateBytes = 12 * $MiB
            retainedHeapBytes = 8 * $MiB
            classes = 250
        }
        regressions = @($regressions)
        comparisons = @($comparisons)
    }
}

function Invoke-SelfTest() {
    function New-SelfTestRun([string]$Hash, [int]$Startup, [int]$WorkingSet,
        [int]$PrivateSet, [int]$Elapsed, [int]$Heap, [int]$Classes) {
        [pscustomobject]@{
            schemaVersion = 1; harness = 'peppol-utils-performance'; status = 'ok';
            host = [pscustomobject]@{ computerName = 'self-test' };
            artifact = [pscustomobject]@{ sha256 = $Hash };
            launcher = [pscustomobject]@{
                status = 'ok'; measuredSampleCount = 1; nativeReadyCount = 1; cleanSampleCount = 1;
                startupMs = [pscustomobject]@{ median = $Startup };
                uiReadyMs = [pscustomobject]@{ median = $Startup };
                peakWorkingSetBytes = [pscustomobject]@{ median = $WorkingSet * $MiB };
                peakPrivateBytes = [pscustomobject]@{ median = $PrivateSet * $MiB }
            };
            scenarios = @([pscustomobject]@{
                status = 'ok'; scenario = 'x'; measuredSampleCount = 1;
                elapsedMsMedian = $Elapsed; heapDeltaBytes = $Heap * $MiB; classDeltaMedian = $Classes
            })
        }
    }
    $base = New-SelfTestRun (('a' * 64) -join '') 100 100 80 100 10 100
    $candidate = New-SelfTestRun (('b' * 64) -join '') 300 130 110 150 20 400
    $result = Compare-Performance $base $candidate
    if ($result.status -ne 'regression' -or $result.regressions.Count -lt 7) {
        throw 'compare-performance self-test did not flag the expected regressions.'
    }

    $missing = New-SelfTestRun (('c' * 64) -join '') 100 100 80 100 10 100
    $missing.scenarios = @()
    try {
        Compare-Performance $base $missing | Out-Null
        throw 'missing scenario coverage was accepted.'
    } catch {
        if ($_.Exception.Message -notmatch 'no measured scenarios') { throw }
    }

    $failed = New-SelfTestRun (('d' * 64) -join '') 100 100 80 100 10 100
    $failed.scenarios[0].status = 'error'
    try {
        Compare-Performance $base $failed | Out-Null
        throw 'error scenario coverage was accepted.'
    } catch {
        if ($_.Exception.Message -notmatch 'incomplete') { throw }
    }

    $mismatched = New-SelfTestRun (('e' * 64) -join '') 100 100 80 100 10 100
    $mismatched.scenarios = @(
        [pscustomobject]@{ status = 'ok'; scenario = 'different'; measuredSampleCount = 1;
            elapsedMsMedian = 100; heapDeltaBytes = 10 * $MiB; classDeltaMedian = 100 })
    try {
        Compare-Performance $base $mismatched | Out-Null
        throw 'mismatched scenario coverage was accepted.'
    } catch {
        if ($_.Exception.Message -notmatch 'scenario coverage') { throw }
    }
    return $result
}

try {
    if ($SelfTest) {
        $result = Invoke-SelfTest
        $result.selfTestPassed = $true
        $result.status = 'self-test-pass'
    } else {
        $result = Compare-Performance (Read-PerformanceJson $BaselinePath) (Read-PerformanceJson $CandidatePath)
    }
    if (-not [string]::IsNullOrWhiteSpace($OutputPath)) {
        $result | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath ([System.IO.Path]::GetFullPath($OutputPath)) -Encoding utf8
    }
    $result | ConvertTo-Json -Depth 12
    if ($result.status -eq 'regression') { exit 1 }
} catch {
    $errorResult = [ordered]@{ schemaVersion = 1; harness = 'peppol-utils-performance-compare'; status = 'error'; errorClass = $_.Exception.GetType().Name; error = $_.Exception.Message }
    $errorResult | ConvertTo-Json -Depth 8
    exit 1
}

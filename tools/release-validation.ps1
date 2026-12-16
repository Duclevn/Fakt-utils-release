[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$OfficialFacturxPdf,
    [Parameter(Mandatory = $true)]
    [string]$OfficialFacturxPdfSha256,
    [Parameter(Mandatory = $true)]
    [string]$FrenchPilotPdf,
    [Parameter(Mandatory = $true)]
    [string]$FrenchPilotPdfSha256
)

$ErrorActionPreference = 'Stop'
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
function Require-RegularFile([string]$path, [string]$label) {
    $resolved = Resolve-Path -LiteralPath $path -ErrorAction SilentlyContinue
    if ($null -eq $resolved -or -not (Test-Path -LiteralPath $resolved.Path -PathType Leaf)) {
        throw "$label is not an available regular file: $path"
    }
    return $resolved.Path
}

function Normalize-ExpectedSha256([string]$value, [string]$label) {
    if ([string]::IsNullOrWhiteSpace($value) -or $value -notmatch '^[0-9a-fA-F]{64}$') {
        throw "$label must be exactly 64 hexadecimal characters."
    }
    return $value.ToLowerInvariant()
}

function Get-Sha256([string]$path) {
    return (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
}

$official = Require-RegularFile $OfficialFacturxPdf 'Official Factur-X PDF'
$pilot = Require-RegularFile $FrenchPilotPdf 'French pilot PDF'
$expectedOfficialSha256 = Normalize-ExpectedSha256 $OfficialFacturxPdfSha256 'Official Factur-X PDF SHA-256'
$expectedPilotSha256 = Normalize-ExpectedSha256 $FrenchPilotPdfSha256 'French pilot PDF SHA-256'

foreach ($path in @($official, $pilot)) {
    $length = (Get-Item -LiteralPath $path).Length
    if ($length -le 0 -or $length -gt 100MB) {
        throw "Protected PDF fixture has an invalid size: $path ($length bytes)."
    }
}

$officialSha256 = Get-Sha256 $official
$pilotSha256 = Get-Sha256 $pilot
if ($officialSha256 -cne $expectedOfficialSha256) {
    throw "Official Factur-X PDF SHA-256 mismatch: expected $expectedOfficialSha256, found $officialSha256."
}
if ($pilotSha256 -cne $expectedPilotSha256) {
    throw "French pilot PDF SHA-256 mismatch: expected $expectedPilotSha256, found $pilotSha256."
}

Write-Host 'Running protected real-artifact validation.'
Write-Host "Official Factur-X PDF SHA-256: $officialSha256"
Write-Host "French pilot PDF SHA-256: $pilotSha256"
Push-Location $repositoryRoot
try {
    & .\mvnw.cmd -B -pl facturx-core -am `
        '-Dtest=FacturxServiceTest' '-DfailIfNoTests=false' `
        "-Dfacturx.sample.pdf=$official" `
        "-Dfacturx.french-pilot.sample.pdf=$pilot" test
    if ($LASTEXITCODE -ne 0) { throw "Real PDF validation failed with exit code $LASTEXITCODE." }
}
finally {
    Pop-Location
}
Write-Host 'Protected real-artifact validation passed.'

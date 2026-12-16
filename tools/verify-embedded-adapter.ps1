[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string] $JarPath
)

$ErrorActionPreference = 'Stop'
$resolvedJar = (Resolve-Path -LiteralPath $JarPath).Path
$jarCommand = $null
if ($env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin\jar.exe'
    if (Test-Path -LiteralPath $candidate) { $jarCommand = $candidate }
}
if (-not $jarCommand) { $jarCommand = (Get-Command jar.exe -ErrorAction Stop).Source }
$entries = @(& $jarCommand tf $resolvedJar)
if ($LASTEXITCODE -ne 0) { throw "Could not inspect core artifact: $resolvedJar" }

if ($entries -notcontains 'com/helger/jaxb/adapter/JAXBHelper.class') {
    throw 'Core artifact does not contain the intentionally embedded ph-jaxb-adapter classes.'
}
$unexpectedServices = @($entries | Where-Object {
    $_ -like 'META-INF/services/com.helger.commons.*'
})
if ($unexpectedServices.Count -gt 0) {
    throw "Core artifact contains ph-jaxb-adapter service descriptors that the workaround must exclude: $($unexpectedServices -join ', ')"
}
Write-Host "Embedded ph-jaxb-adapter provenance check passed: $resolvedJar"

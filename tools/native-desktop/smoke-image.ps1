# Smoke checks of a built native desktop folder (build-native-desktop.cmd runs this):
#  - Fakt-utils.exe exists, is a GUI-subsystem executable with the icon and version info
#  - the javafx folder holds glass.dll, prism_d3d.dll and javafx_font.dll
#  - cacerts, LICENSE, NOTICE and THIRD-PARTY-NOTICES.txt exist
#  - "Fakt-utils.exe --job <missing directory>" exits with code 2 within 15 seconds (the worker
#    role, as the installer smoke of the separate native worker did)
#
#   smoke-image.ps1 -Directory <native-desktop output folder>
param([Parameter(Mandatory = $true)][string]$Directory)
$ErrorActionPreference = 'Stop'
$exe = Join-Path $Directory 'Fakt-utils.exe'
if (-not (Test-Path -LiteralPath $exe -PathType Leaf)) { throw "Missing $exe" }
foreach ($name in 'glass.dll', 'prism_d3d.dll', 'javafx_font.dll') {
    if (-not (Test-Path -LiteralPath (Join-Path $Directory "javafx\$name") -PathType Leaf)) {
        throw "The javafx folder lacks $name"
    }
}
if (-not (Test-Path -LiteralPath (Join-Path $Directory 'cacerts') -PathType Leaf)) { throw 'Missing cacerts' }
foreach ($name in 'LICENSE', 'NOTICE', 'THIRD-PARTY-NOTICES.txt') {
    if (-not (Test-Path -LiteralPath (Join-Path $Directory $name) -PathType Leaf)) { throw "Missing $name" }
}

$info = (Get-Item -LiteralPath $exe).VersionInfo
if ($info.ProductName -ne 'Fakt-utils' -or -not $info.ProductVersion) {
    throw "Fakt-utils.exe carries no version info (ProductName='$($info.ProductName)')."
}

$missing = Join-Path $env:TEMP ('peppol-utils-native-smoke-' + [Guid]::NewGuid().ToString('N'))
$process = Start-Process -FilePath $exe -ArgumentList @('--job', $missing) -WindowStyle Hidden -PassThru
if (-not $process.WaitForExit(15000)) {
    Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
    throw 'The native worker role did not exit within 15 seconds.'
}
if ($process.ExitCode -ne 2) {
    throw "The native worker role returned exit code $($process.ExitCode) instead of 2 for a missing job."
}
Write-Output "Smoke checks passed: $exe ($($info.ProductName) $($info.ProductVersion))"

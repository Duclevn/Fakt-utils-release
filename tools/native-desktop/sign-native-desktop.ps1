# Authenticode-sign the application's own binaries in the native desktop folder: Fakt-utils.exe,
# the shim DLLs native-image emits (java.dll and jvm.dll carry no signature) and the OpenJFX DLLs
# (also unsigned upstream). Every other DLL is a signed JDK library and is left alone. The
# installer build calls this only when SIGNTOOL_EXE and SIGN_CERT_SHA1 are configured.
#
#   sign-native-desktop.ps1 -SignTool <signtool.exe> -CertificateSha1 <thumbprint> -Directory <folder>
param(
    [Parameter(Mandatory = $true)][string]$SignTool,
    [Parameter(Mandatory = $true)][string]$CertificateSha1,
    [Parameter(Mandatory = $true)][string]$Directory
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $SignTool -PathType Leaf)) { throw "signtool.exe was not found: $SignTool" }
$unsigned = @(Get-ChildItem -LiteralPath $Directory -Recurse -File -Include *.exe, *.dll |
    Where-Object { (Get-AuthenticodeSignature -LiteralPath $_.FullName).Status -eq 'NotSigned' } |
    ForEach-Object FullName)
if ($unsigned.Count -eq 0) { throw "Nothing to sign in $Directory." }
if (-not ($unsigned | Where-Object { $_ -like '*\Fakt-utils.exe' })) { throw 'Fakt-utils.exe is already signed or missing.' }
Write-Output ("Signing {0} files:" -f $unsigned.Count)
$unsigned | ForEach-Object { Write-Output ('  ' + $_.Substring($Directory.TrimEnd('\').Length + 1)) }
& $SignTool sign /sha1 $CertificateSha1 /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 @unsigned
if ($LASTEXITCODE -ne 0) { throw "signtool sign failed with exit code $LASTEXITCODE" }
& $SignTool verify /pa @unsigned
if ($LASTEXITCODE -ne 0) { throw "signtool verify failed with exit code $LASTEXITCODE" }

# Compile the Win32 resources of the native desktop executable (Fakt-utils.exe): the application
# icon, the VERSIONINFO block and the application manifest. build-native-desktop.cmd links the
# resulting .res into the executable. rc.exe must be on PATH (a Visual Studio developer prompt).
#
#   make-resources.ps1 -Version 2.4.5 -OutDirectory <dir>
param(
    [Parameter(Mandatory = $true)][string]$Version,
    [Parameter(Mandatory = $true)][string]$OutDirectory
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$icon = Join-Path $root 'installer\windows\peppol-utils.ico'
$manifestTemplate = Join-Path $root 'facturx-desktop\native-desktop\resources\peppol-utils.manifest'
foreach ($path in @($icon, $manifestTemplate)) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing resource input: $path" }
}
if ($Version -notmatch '^(\d+)\.(\d+)\.(\d+)$') { throw "Unexpected version: $Version" }
$numeric = "$($Matches[1]),$($Matches[2]),$($Matches[3]),0"
$dotted = "$($Matches[1]).$($Matches[2]).$($Matches[3]).0"
if (-not (Get-Command rc.exe -ErrorAction SilentlyContinue)) { throw 'rc.exe was not found; run from a Visual Studio developer prompt.' }

New-Item -ItemType Directory -Force -Path $OutDirectory | Out-Null
$manifest = Join-Path $OutDirectory 'peppol-utils.manifest'
(Get-Content -Raw -LiteralPath $manifestTemplate).Replace('@VERSION@', $Version) |
    Set-Content -NoNewline -Encoding utf8 -LiteralPath $manifest

function Escape([string]$path) { $path.Replace('\', '\\') }
$rc = Join-Path $OutDirectory 'peppol-utils.rc'
@"
#include <winuser.h>
#include <winver.h>

1 ICON "$(Escape $icon)"
1 RT_MANIFEST "$(Escape $manifest)"

VS_VERSION_INFO VERSIONINFO
 FILEVERSION $numeric
 PRODUCTVERSION $numeric
 FILEFLAGSMASK VS_FFI_FILEFLAGSMASK
 FILEFLAGS 0
 FILEOS VOS_NT_WINDOWS32
 FILETYPE VFT_APP
 FILESUBTYPE VFT2_UNKNOWN
BEGIN
  BLOCK "StringFileInfo"
  BEGIN
    BLOCK "040904B0"
    BEGIN
      VALUE "CompanyName", "Fakt-utils"
      VALUE "FileDescription", "Fakt-utils"
      VALUE "FileVersion", "$dotted"
      VALUE "InternalName", "Fakt-utils"
      VALUE "OriginalFilename", "Fakt-utils.exe"
      VALUE "ProductName", "Fakt-utils"
      VALUE "ProductVersion", "$Version"
    END
  END
  BLOCK "VarFileInfo"
  BEGIN
    VALUE "Translation", 0x0409, 1200
  END
END
"@ | Set-Content -Encoding ascii -LiteralPath $rc

$res = Join-Path $OutDirectory 'peppol-utils.res'
& rc.exe /nologo /fo $res $rc
if ($LASTEXITCODE -ne 0) { throw "rc.exe failed with exit code $LASTEXITCODE" }
Write-Output $res

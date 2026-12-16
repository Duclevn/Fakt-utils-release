<#
.SYNOPSIS
  Packs the native desktop folder as an MSIX for the Microsoft Store.

.DESCRIPTION
  Stages Fakt-utils.exe and its DLLs (facturx-desktop\target\native-desktop, built by
  build-native-desktop.cmd), draws the tile logos from peppol-utils-logo-1024.png (beside this script), writes
  AppxManifest.xml from the template and runs makeappx.exe. The package is UNSIGNED unless -SelfSign is
  given: the Store signs a submitted MSIX itself, and a self-signed test package installs only after its
  certificate is trusted by an administrator.

  IdentityName and Publisher must be the values Partner Center shows for the reserved name (Product
  identity > Package/Identity/Name and Package/Identity/Publisher). The defaults are placeholders.

.EXAMPLE
  .\installer\windows\msix\build-msix.ps1
  Add-AppxPackage -AllowUnsigned .\facturx-desktop\target\msix\Fakt-utils-2.4.5.0-x64.msix   # Developer Mode, Windows 11 24H2+
#>
param(
    [string]$SourceDir = '',
    [string]$OutputDir = '',
    [string]$Version = '',
    [string]$IdentityName = 'Duclevn.PeppolUtils',
    [string]$Publisher = 'CN=Peppol-utils Test',
    [string]$PublisherDisplayName = 'Fakt-utils',
    [switch]$SelfSign,
    # Keeps the staged folder: Add-AppxPackage -Register <OutputDir>\stage\AppxManifest.xml installs it loose in Developer Mode, without a signature or administrator rights.
    [switch]$KeepStage
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
if (-not $SourceDir) { $SourceDir = Join-Path $repo 'facturx-desktop\target\native-desktop' }
if (-not $OutputDir) { $OutputDir = Join-Path $repo 'facturx-desktop\target\msix' }
if (-not $Version) {
    $pom = Get-Content -Raw (Join-Path $repo 'pom.xml')
    # The first <version> in the root pom is the reactor's own.
    $Version = [regex]::Match($pom, '<version>(\d+\.\d+\.\d+)</version>').Groups[1].Value
    if (-not $Version) { throw 'The version could not be read from pom.xml; pass -Version.' }
}
if ($Version -notmatch '^\d+\.\d+\.\d+$') { throw "Version must be x.y.z, got '$Version'." }
# The Store reserves the fourth part of an MSIX version for itself: it must be 0.
$msixVersion = "$Version.0"
if (-not (Test-Path (Join-Path $SourceDir 'Fakt-utils.exe'))) { throw "Fakt-utils.exe not found in $SourceDir; run build-native-desktop.cmd first." }
foreach ($legal in 'LICENSE', 'NOTICE', 'THIRD-PARTY-NOTICES.txt') {
    if (-not (Test-Path (Join-Path $SourceDir $legal))) { throw "$legal not found in $SourceDir; rebuild with build-native-desktop.cmd." }
}

$kits = Get-ChildItem 'C:\Program Files (x86)\Windows Kits\10\bin' -Directory -ErrorAction SilentlyContinue |
    Where-Object { Test-Path (Join-Path $_.FullName 'x64\makeappx.exe') } | Sort-Object Name -Descending
if (-not $kits) { throw 'makeappx.exe (Windows SDK) was not found.' }
$bin = Join-Path $kits[0].FullName 'x64'

$stage = Join-Path $OutputDir 'stage'
if (Test-Path $stage) { Remove-Item -Recurse -Force $stage }
New-Item -ItemType Directory -Force $stage, (Join-Path $stage 'Assets') | Out-Null
Copy-Item -Recurse -Force (Join-Path $SourceDir '*') $stage

# Tile logos: the app logo on a transparent square, smoothed (System.Drawing cannot read the icon's PNG-compressed 256px image).
Add-Type -AssemblyName System.Drawing
$source = [System.Drawing.Image]::FromFile((Join-Path $PSScriptRoot 'peppol-utils-logo-1024.png'))
$assets = [System.Collections.Generic.List[object]]::new()
foreach ($asset in @(@('Square44x44Logo', 44), @('Square150x150Logo', 150), @('StoreLogo', 50))) { $assets.Add($asset) }
# The taskbar, Start's app list, Open with and the title bar draw the 44x44 logo. Without the targetsize
# "unplated" forms (found through resources.pri, below) Windows puts it on a plate of the accent colour.
foreach ($target in 16, 20, 24, 30, 32, 36, 40, 48, 60, 64, 72, 80, 96, 256) {
    foreach ($form in '', '_altform-unplated', '_altform-lightunplated') {
        $assets.Add(@("Square44x44Logo.targetsize-$target$form", $target))
    }
}
foreach ($asset in $assets) {
    $size = $asset[1]
    $bitmap = New-Object System.Drawing.Bitmap($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bitmap)
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)
    # The 1024px source already carries its own margin.
    $g.DrawImage($source, 0, 0, $size, $size)
    $g.Dispose()
    $bitmap.Save((Join-Path $stage "Assets\$($asset[0]).png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $bitmap.Dispose()
}
$source.Dispose()

$manifest = Get-Content -Raw (Join-Path $PSScriptRoot 'AppxManifest.template.xml')
$manifest = $manifest.Replace('{{IDENTITY_NAME}}', $IdentityName).Replace('{{PUBLISHER}}', $Publisher).
    Replace('{{PUBLISHER_DISPLAY_NAME}}', $PublisherDisplayName).Replace('{{VERSION}}', $msixVersion)
[System.IO.File]::WriteAllText((Join-Path $stage 'AppxManifest.xml'), $manifest, (New-Object System.Text.UTF8Encoding($false)))

# resources.pri indexes the qualified logos (targetsize, altform); without it Windows sees only the plain files.
# It is built from a copy of Assets and the manifest alone, so the DLLs are not indexed.
$priRoot = Join-Path $OutputDir 'pri'
if (Test-Path $priRoot) { Remove-Item -Recurse -Force $priRoot }
New-Item -ItemType Directory -Force $priRoot | Out-Null
Copy-Item -Recurse (Join-Path $stage 'Assets') $priRoot
Copy-Item (Join-Path $stage 'AppxManifest.xml') $priRoot
$priConfig = Join-Path $OutputDir 'priconfig.xml'
& (Join-Path $bin 'makepri.exe') createconfig /cf $priConfig /dq en-US /pv 10.0.0 /o | Out-Null
if ($LASTEXITCODE -ne 0) { throw "makepri createconfig failed with exit code $LASTEXITCODE" }
# One resources.pri: drop the split into per-scale/per-language resource packages, which only bundles use.
[xml]$config = Get-Content -Raw $priConfig
$packaging = $config.resources.SelectSingleNode('packaging')
if ($packaging) { [void]$config.resources.RemoveChild($packaging) }
$config.Save($priConfig)
& (Join-Path $bin 'makepri.exe') new /pr $priRoot /cf $priConfig /mn (Join-Path $priRoot 'AppxManifest.xml') /of (Join-Path $stage 'resources.pri') /o | Out-Null
if ($LASTEXITCODE -ne 0) { throw "makepri new failed with exit code $LASTEXITCODE" }
Remove-Item -Recurse -Force $priRoot, $priConfig

$package = Join-Path $OutputDir "Fakt-utils-$msixVersion-x64.msix"
if (Test-Path $package) { Remove-Item -Force $package }
& (Join-Path $bin 'makeappx.exe') pack /d $stage /p $package /o
if ($LASTEXITCODE -ne 0) { throw "makeappx failed with exit code $LASTEXITCODE" }

if ($SelfSign) {
    $cert = New-SelfSignedCertificate -Type Custom -Subject $Publisher -KeyUsage DigitalSignature -FriendlyName 'Fakt-utils MSIX test' `
        -CertStoreLocation 'Cert:\CurrentUser\My' -TextExtension @('2.5.29.37={text}1.3.6.1.5.5.7.3.3', '2.5.29.19={text}')
    & (Join-Path $bin 'signtool.exe') sign /fd SHA256 /sha1 $cert.Thumbprint $package
    if ($LASTEXITCODE -ne 0) { throw "signtool failed with exit code $LASTEXITCODE" }
    Export-Certificate -Cert $cert -FilePath (Join-Path $OutputDir 'Fakt-utils-test.cer') | Out-Null
    "Signed with a test certificate (Fakt-utils-test.cer). An administrator must import it into LocalMachine\TrustedPeople before Add-AppxPackage accepts it."
}
if (-not $KeepStage) { Remove-Item -Recurse -Force $stage }
$info = Get-Item $package
"MSIX: $($info.FullName) ($([math]::Round($info.Length / 1MB, 1)) MB), identity $IdentityName, publisher $Publisher, version $msixVersion"

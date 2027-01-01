<#
.SYNOPSIS
    Generates legal\THIRD-PARTY-NOTICES.txt from the libraries bundled in the desktop build.

.DESCRIPTION
    Reads the build's dependency list (facturx-desktop\target\generated-resources\dependency-list\...\dependencies.txt,
    written by "mvnw compile"), finds each library's license in its POM in the local Maven repository (following
    the parent chain), collects the NOTICE files found in the library JARs, and writes one notice file with the
    list of libraries, the notices, the notes on the components Maven does not list (native runtime, JavaFX
    natives, rule sets, code lists) and the full text of every license used (legal\licenses\*.txt).

    A license name that is not mapped below stops the script: a new license must be reviewed by a person before
    it ships. The output has no date or machine path, so a change in it is a change in the libraries.

.EXAMPLE
    .\mvnw.cmd -q -pl facturx-desktop -am compile
    .\tools\legal\generate-third-party-notices.ps1
#>
[CmdletBinding()]
param(
    [string] $DependencyList,
    [string] $Repository = (Join-Path $env:USERPROFILE '.m2\repository'),
    [string] $Output
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$LF = [string][char]10
$CRLF = ([string][char]13) + $LF

$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if (-not $DependencyList) {
    $DependencyList = Join-Path $root 'facturx-desktop\target\generated-resources\dependency-list\com\facturxutils\desktop\dependencies.txt'
}
if (-not $Output) { $Output = Join-Path $root 'legal\THIRD-PARTY-NOTICES.txt' }
$licenseDir = Join-Path $root 'legal\licenses'
if (-not (Test-Path -LiteralPath $DependencyList)) {
    throw "Dependency list not found: $DependencyList. Run '.\mvnw.cmd -q -pl facturx-desktop -am compile' first."
}

# License id -> file in legal\licenses and display title
$licenseInfo = [ordered]@{
    'Apache-2.0'                       = @{ File = 'Apache-2.0.txt';                       Title = 'Apache License, Version 2.0' }
    'MPL-2.0'                          = @{ File = 'MPL-2.0.txt';                          Title = 'Mozilla Public License, Version 2.0' }
    'BSD-2-Clause'                     = @{ File = 'BSD-2-Clause.txt';                     Title = 'BSD 2-Clause License' }
    'BSD-3-Clause'                     = @{ File = 'BSD-3-Clause.txt';                     Title = 'BSD 3-Clause License (includes the Eclipse Distribution License 1.0)' }
    'MIT'                              = @{ File = 'MIT.txt';                              Title = 'MIT License (includes the Bouncy Castle Licence)' }
    'GPL-2.0-with-classpath-exception' = @{ File = 'GPL-2.0-with-classpath-exception.txt'; Title = 'GNU General Public License, version 2, with the Classpath Exception' }
    'EUPL-1.2'                         = @{ File = 'EUPL-1.2.txt';                         Title = 'European Union Public Licence, version 1.2' }
}

function Resolve-LicenseId([string[]] $names) {
    $joined = ($names -join ' | ')
    # Dual-licensed libraries: the choice is made here and printed in section 2 of the output.
    if ($joined -match 'GPL' -and $joined -match 'MPL|Mozilla') { return 'MPL-2.0' }
    if ($joined -match 'BSD 2-Clause' -and $joined -match 'GPL') { return 'BSD-2-Clause' }
    if ($joined -match '^GPLv2\+CE$') { return 'GPL-2.0-with-classpath-exception' }
    if ($joined -match 'GPL') { throw "Unreviewed GPL license: $joined" }
    if ($joined -match 'Apache') { return 'Apache-2.0' }
    if ($joined -match 'Mozilla Public|MPL') { return 'MPL-2.0' }
    if ($joined -match 'Bouncy Castle|^MIT') { return 'MIT' }
    if ($joined -match 'BSD 2|BSD-2') { return 'BSD-2-Clause' }
    if ($joined -match 'EDL|Eclipse Distribution|BSD 3|BSD-3|\(New\) BSD|^BSD$') { return 'BSD-3-Clause' }
    throw "Unmapped license '$joined'. Review it, then add it to Resolve-LicenseId."
}

$pomCache = @{}
function Get-PomInfo([string] $group, [string] $artifact, [string] $version) {
    $key = $group + ':' + $artifact + ':' + $version
    if ($pomCache.ContainsKey($key)) { return $pomCache[$key] }
    $path = Join-Path $Repository ('{0}\{1}\{2}\{1}-{2}.pom' -f ($group -replace '\.', '\'), $artifact, $version)
    if (-not (Test-Path -LiteralPath $path)) { throw "POM not found in the local repository: $path" }
    $xml = [xml](Get-Content -LiteralPath $path -Raw -Encoding UTF8)
    $project = $xml.project
    $licenses = @()
    if ($project.licenses -and $project.licenses.license) {
        $licenses = @($project.licenses.license | ForEach-Object { ([string]$_.name).Trim() })
    }
    $name = if ($project.name) { ([string]$project.name).Trim() } else { $null }
    $url = if ($project.url) { ([string]$project.url).Trim() } else { $null }
    if ($url -match '\$\{') { $url = $null }
    if ($project.parent) {
        $parent = Get-PomInfo ([string]$project.parent.groupId) ([string]$project.parent.artifactId) ([string]$project.parent.version)
        if (-not $licenses) { $licenses = $parent.Licenses }
        if (-not $url) { $url = $parent.Url }
    }
    if (-not $name -or $name -match '\$\{') { $name = $artifact }
    $info = [pscustomobject]@{ Licenses = $licenses; Name = $name; Url = $url }
    $pomCache[$key] = $info
    return $info
}

# --- 1. the libraries ---------------------------------------------------------------------
$libraries = @{}
foreach ($line in Get-Content -LiteralPath $DependencyList) {
    if ($line -notmatch '^\s+([^\s:]+:[^\s:]+:[^\s]+)') { continue }
    $parts = $Matches[1].Split(':')
    # group:artifact:type:version:scope  or  group:artifact:type:classifier:version:scope
    $group = $parts[0]; $artifact = $parts[1]
    $version = if ($parts.Count -ge 6) { $parts[4] } else { $parts[3] }
    $classifier = if ($parts.Count -ge 6) { $parts[3] } else { '' }
    $key = $group + ':' + $artifact + ':' + $version
    if ($libraries.ContainsKey($key)) { continue }
    $info = Get-PomInfo $group $artifact $version
    if (-not $info.Licenses) { throw "No license declared for $key" }
    $libraries[$key] = [pscustomobject]@{
        Group = $group; Artifact = $artifact; Version = $version; Classifier = $classifier
        Name = $info.Name; Url = $info.Url; Declared = ($info.Licenses -join ' | ')
        LicenseId = (Resolve-LicenseId $info.Licenses)
    }
}
if ($libraries.Count -lt 50) { throw "Only $($libraries.Count) libraries found in $DependencyList; the list looks wrong." }
$sorted = $libraries.Values | Sort-Object LicenseId, Name, Version

# --- 2. the notices shipped inside the JARs -----------------------------------------------
$noticeGroups = [ordered]@{}
foreach ($lib in ($libraries.Values | Sort-Object Artifact, Version)) {
    $suffix = if ($lib.Classifier) { '-' + $lib.Classifier } else { '' }
    $jar = Join-Path $Repository ('{0}\{1}\{2}\{1}-{2}{3}.jar' -f ($lib.Group -replace '\.', '\'), $lib.Artifact, $lib.Version, $suffix)
    if (-not (Test-Path -LiteralPath $jar)) { continue }
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
    try {
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -notmatch '^(META-INF/)?NOTICE(\.txt|\.md)?$') { continue }
            $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
            try { $text = $reader.ReadToEnd() } finally { $reader.Dispose() }
            $kept = ($text -replace $CRLF, $LF) -split $LF | Where-Object { $_ -notmatch '^\[//\]: #' }
            $text = (($kept -join $LF) -replace ($LF + '{3,}'), ($LF + $LF)).Trim()
            if (-not $text) { continue }
            if (-not $noticeGroups.Contains($text)) { $noticeGroups[$text] = New-Object System.Collections.Generic.List[string] }
            $noticeGroups[$text].Add($lib.Name + ' ' + $lib.Version)
        }
    } finally { $zip.Dispose() }
}

# --- 3. write -----------------------------------------------------------------------------
$sb = New-Object System.Text.StringBuilder
function Add-Line([string] $s = '') { [void]$sb.Append($s).Append($LF) }
function Add-Rule([string] $title) {
    Add-Line ('=' * 78); Add-Line $title; Add-Line ('=' * 78); Add-Line
}

Add-Line 'FAKT-UTILS - THIRD-PARTY NOTICES'
Add-Line
Add-Line 'Fakt-utils is distributed under the Apache License, Version 2.0 (see LICENSE and NOTICE).'
Add-Line 'The third-party components listed below retain their own licenses. Section 5'
Add-Line 'reproduces the license texts.'
Add-Line
Add-Line 'This file is generated by tools/legal/generate-third-party-notices.ps1 from the libraries bundled in'
Add-Line 'the build. Do not edit it by hand.'
Add-Line
Add-Line 'Contents'
Add-Line '  1. Libraries'
Add-Line '  2. Where a library offers a choice of license'
Add-Line '  3. Other components and data'
Add-Line '  4. Notices supplied by the libraries'
Add-Line '  5. License texts'
Add-Line

Add-Rule '1. LIBRARIES'
Add-Line "$($libraries.Count) Java libraries are bundled. They are grouped by the license under which Fakt-utils uses them."
Add-Line 'The BSD and MIT licenses name the copyright holder of each project; the holder is given in the'
Add-Line "library's own project page and notices (section 4), not repeated in the license text of section 5."
Add-Line
foreach ($group in ($sorted | Group-Object LicenseId)) {
    Add-Line ($group.Name + ' - ' + $licenseInfo[$group.Name].Title)
    foreach ($lib in $group.Group) {
        $url = if ($lib.Url) { ' - ' + $lib.Url } else { '' }
        Add-Line ('  * ' + $lib.Name + ' ' + $lib.Version + ' [' + $lib.Group + ':' + $lib.Artifact + ']' + $url)
    }
    Add-Line
}

Add-Rule '2. WHERE A LIBRARY OFFERS A CHOICE OF LICENSE'
$duals = $sorted | Where-Object { $_.Declared -match ' \| ' }
if ($duals) {
    foreach ($lib in $duals) {
        Add-Line ('  * ' + $lib.Name + ' ' + $lib.Version + ': offered under ' + $lib.Declared + '. Fakt-utils uses it under ' + $lib.LicenseId + '.')
    }
    Add-Line
}
Add-Line 'Libraries under the Mozilla Public License 2.0 (veraPDF, Saxon-HE, Mozilla Rhino) are used in the form'
Add-Line 'published by their projects. In the compiled form of Fakt-utils they are compiled or optimized together'
Add-Line 'with the rest of the program. Their source code is available from:'
Add-Line '  * veraPDF:        https://github.com/veraPDF'
Add-Line '  * Saxon-HE:       https://github.com/Saxonica/Saxon-HE'
Add-Line '  * Mozilla Rhino:  https://github.com/mozilla/rhino'
Add-Line

Add-Rule '3. OTHER COMPONENTS AND DATA'
Add-Line @'
Native runtime (the Windows application: Fakt-utils.exe and the files beside it)
  The Windows application is compiled with GraalVM Community Edition 25 (native-image). Fakt-utils.exe
  therefore contains code of the GraalVM runtime (Substrate VM) and of the OpenJDK class library, both
  licensed under the GNU General Public License, version 2, with the Classpath Exception. The folder also
  holds java.dll, jvm.dll and other native libraries that native-image emits or takes from the JDK, and
  "cacerts", the JDK trust store. The JDK's native libraries (awt.dll, fontmanager.dll, freetype.dll, lcms.dll,
  javajpeg.dll and others) contain third-party code such as FreeType, LittleCMS and the IJG JPEG library, under
  the licenses in the OpenJDK legal notices (https://github.com/openjdk/jdk, folder src/java.desktop/share/legal).
  Portions of this software are copyright (c) The FreeType Project (www.freetype.org). All rights reserved.
  The source code of these components is available from:
    * GraalVM Community Edition: https://github.com/oracle/graal
    * OpenJDK:                   https://github.com/openjdk/jdk
  The Fakt-utils code itself is not covered by the GPL: the Classpath Exception allows it to be linked
  with these components under other terms.

JavaFX (the "javafx" folder and the JavaFX libraries above)
  JavaFX is licensed under the GNU General Public License, version 2, with the Classpath Exception. Its native
  libraries (glass.dll, prism_*.dll, javafx_font.dll, javafx_iio.dll and others) can contain third-party code
  under the licenses listed in the OpenJFX legal notices. Source code and those notices:
    * https://github.com/openjdk/jfx  (folder "legal" for the third-party licenses)
  The folder also holds the Microsoft Visual C++ and Universal C runtime libraries (vcruntime140*.dll,
  msvcp140*.dll, ucrtbase.dll and the api-ms-win-*.dll files), which Microsoft allows applications to
  redistribute.

Validation rule sets (inside the phive-rules-* libraries)
  The rule sets Fakt-utils validates against are bundled in the phive-rules libraries, converted by their
  author from the upstream Schematron sources: EN 16931 (CEN/TC 434), XRechnung (KoSIT), ZUGFeRD/Factur-X
  (FeRD and FNFE-MPE), France CTC (FNFE-MPE and AIFE), Peppol BIS and PINT AE (OpenPeppol), SI-UBL and NLCIUS-CII
  (Peppolautoriteit NL), CIUS-RO (Ministry of Finance of Romania), HR eRacun (Ministry of Finance of Croatia,
  https://porezna.gov.hr/fiskalizacija/bezgotovinski-racuni/eracun) and SRBDT (Serbia).
  The ebInterface schemas (AUSTRIAPRO) come with the ph-ebinterface library, and the FatturaPA schemas (Agenzia
  delle Entrate, https://www.fatturapa.gov.it) with the ph-fatturapa library. The KSeF schemas (Ministry of Finance
  of Poland, https://github.com/CIRFMF/ksef-docs, Copyright (c) 2025 Ministerstwo Finansow) are licensed under the
  MIT License (section 5). Their origins and licenses
  are stated in the notices of section 4. Some EN 16931 rule versions (1.3.0 and later) and the Peppol BIS rules
  that embed them, CIUS-RO and SRBDT are licensed under the European Union Public Licence 1.2 (section 5); the upstream source
  repositories named in the notices hold the original source files.

Peppol code lists
  The "Tools > Peppol code lists" page shows the OpenPeppol eDEC Code Lists v9.8, copyright OpenPeppol AISBL,
  from https://docs.peppol.eu/edelivery/codelists/ (the page states the Apache License, Version 2.0).

Anonymization stylesheets
  The anonymization overrides of Fakt-utils extend the ph-redact stylesheets (Apache License, Version 2.0).

Trademarks
  Peppol is a trademark of OpenPeppol AISBL. Fakt-utils is not affiliated with or endorsed by OpenPeppol,
  CEN, FNFE-MPE, FeRD, KoSIT or the French tax administration. Other names belong to their owners.
'@
Add-Line

Add-Rule '4. NOTICES SUPPLIED BY THE LIBRARIES'
Add-Line 'The following notice files come with the libraries. Identical notices are printed once.'
Add-Line
$n = 0
foreach ($text in $noticeGroups.Keys) {
    $n++
    $who = ($noticeGroups[$text] | Sort-Object -Unique) -join ', '
    Add-Line ('--- Notice ' + $n + ', supplied with: ' + $who)
    Add-Line
    Add-Line $text
    Add-Line
}

Add-Rule '5. LICENSE TEXTS'
foreach ($id in $licenseInfo.Keys) {
    $file = Join-Path $licenseDir $licenseInfo[$id].File
    if (-not (Test-Path -LiteralPath $file)) { throw "Missing license text: $file" }
    Add-Line ('-' * 78)
    Add-Line ($id + ' - ' + $licenseInfo[$id].Title)
    Add-Line ('-' * 78)
    Add-Line
    Add-Line (((Get-Content -LiteralPath $file -Raw -Encoding UTF8) -replace $CRLF, $LF).Trim())
    Add-Line
}

# A here-string inherits the script's checkout line endings.
$content = ($sb.ToString() -replace $CRLF, $LF) -replace $LF, $CRLF
[System.IO.File]::WriteAllText($Output, $content, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "Wrote $Output ($($libraries.Count) libraries, $($noticeGroups.Count) distinct notices)"

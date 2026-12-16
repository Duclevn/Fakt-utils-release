# Copy the JavaFX Windows DLLs that the shaded desktop JAR carries (the platform artefact Maven
# resolved for javafx-graphics) into <OutDirectory>, and refuse them unless they have exactly the
# version of the JavaFX classes compiled into the native image: JavaFX's Java and native halves
# must match, or the window fails at start-up in ways that look unrelated.
#
#   stage-javafx.ps1 -Jar <shaded jar> -OutDirectory <dir> -Pom <root pom.xml>
param(
    [Parameter(Mandatory = $true)][string]$Jar,
    [Parameter(Mandatory = $true)][string]$OutDirectory,
    [Parameter(Mandatory = $true)][string]$Pom
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$pomText = Get-Content -Raw -LiteralPath $Pom
if ($pomText -notmatch '<javafx\.version>([^<]+)</javafx\.version>') { throw "javafx.version was not found in $Pom" }
$expected = $Matches[1].Trim()

if (Test-Path -LiteralPath $OutDirectory) { Remove-Item -Recurse -Force -LiteralPath $OutDirectory }
New-Item -ItemType Directory -Force -Path $OutDirectory | Out-Null
$zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
try {
    $count = 0
    foreach ($entry in $zip.Entries) {
        # The JavaFX natives sit at the root of the shaded JAR; nested paths are other libraries.
        if ($entry.FullName -match '^[^/]+\.dll$') {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile(
                $entry, (Join-Path $OutDirectory $entry.Name), $true)
            $count++
        }
    }
} finally {
    $zip.Dispose()
}
if ($count -eq 0) {
    throw "$Jar carries no JavaFX DLLs; build it with the default Maven profile (not -Puniversal)."
}
foreach ($required in 'glass.dll', 'prism_d3d.dll', 'javafx_font.dll') {
    if (-not (Test-Path -LiteralPath (Join-Path $OutDirectory $required))) { throw "Missing JavaFX DLL: $required" }
}
foreach ($name in 'glass.dll', 'prism_d3d.dll', 'javafx_font.dll', 'prism_common.dll') {
    $path = Join-Path $OutDirectory $name
    if (-not (Test-Path -LiteralPath $path)) { continue }
    $actual = (Get-Item -LiteralPath $path).VersionInfo.FileVersion
    if ($actual -ne $expected) {
        throw "$name is version $actual but the compiled JavaFX classes are $expected."
    }
}
Write-Output "Staged $count JavaFX $expected DLLs in $OutDirectory"

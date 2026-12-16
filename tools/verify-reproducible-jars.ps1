[CmdletBinding()]
param(
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$temporaryRoot = Join-Path ([IO.Path]::GetTempPath()) ('peppol-utils-repro-' + [Guid]::NewGuid().ToString('N'))
$firstBuild = Join-Path $temporaryRoot 'first'
$secondBuild = Join-Path $temporaryRoot 'second'

New-Item -ItemType Directory -Path $firstBuild, $secondBuild -Force | Out-Null
try {
    Push-Location $repositoryRoot
    if (-not $SkipBuild) {
        & .\mvnw.cmd -B clean package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw "First reproducibility build failed with exit code $LASTEXITCODE." }
    }

    $jarPaths = @(Get-ChildItem -Path . -Recurse -File -Filter '*.jar' |
        Where-Object { $_.FullName -match '\\target\\' -and $_.FullName -notmatch '\\target\\dependency-' })
    if ($jarPaths.Count -eq 0) {
        throw 'No Maven JARs were found. Run without -SkipBuild or build the reactor first.'
    }
    foreach ($jar in $jarPaths) {
        $relative = $jar.FullName.Substring($repositoryRoot.Length).TrimStart('\')
        $destination = Join-Path $firstBuild $relative
        New-Item -ItemType Directory -Path (Split-Path $destination) -Force | Out-Null
        Copy-Item -LiteralPath $jar.FullName -Destination $destination
    }

    & .\mvnw.cmd -B clean package -DskipTests
    if ($LASTEXITCODE -ne 0) { throw "Second reproducibility build failed with exit code $LASTEXITCODE." }
    foreach ($first in Get-ChildItem -Path $firstBuild -Recurse -File -Filter '*.jar') {
        $relative = $first.FullName.Substring($firstBuild.Length).TrimStart('\')
        $second = Join-Path (Get-Location) $relative
        if (-not (Test-Path -LiteralPath $second -PathType Leaf)) {
            throw "Second build did not produce $relative."
        }
        $firstHash = (Get-FileHash -LiteralPath $first.FullName -Algorithm SHA256).Hash
        $secondHash = (Get-FileHash -LiteralPath $second -Algorithm SHA256).Hash
        if ($firstHash -ne $secondHash) {
            throw "Non-reproducible JAR: $relative ($firstHash vs $secondHash)."
        }
        $destination = Join-Path $secondBuild $relative
        New-Item -ItemType Directory -Path (Split-Path $destination) -Force | Out-Null
        Copy-Item -LiteralPath $second -Destination $destination
    }
    Write-Host "Reproducible JAR check passed for $((Get-ChildItem $firstBuild -Recurse -Filter '*.jar').Count) archives."
}
finally {
    Pop-Location
    if (Test-Path -LiteralPath $temporaryRoot) {
        Remove-Item -LiteralPath $temporaryRoot -Recurse -Force
    }
}

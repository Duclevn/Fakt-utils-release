[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $ArtifactPath,
    [Parameter(Mandatory = $true)]
    [string] $SeedsPath,
    [Parameter(Mandatory = $true)]
    [string] $DestinationRoot
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Resolve-File([string]$Path, [string]$Label) {
    $full = [System.IO.Path]::GetFullPath($Path)
    if (-not [System.IO.File]::Exists($full)) {
        throw "$Label does not exist: $full"
    }
    return $full
}

function Resolve-DirectoryPath([string]$Path, [string]$Label) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        throw "$Label is required and must point outside the repository."
    }
    $full = [System.IO.Path]::GetFullPath($Path)
    if ([System.IO.Path]::GetPathRoot($full) -eq $full) {
        throw "$Label must not be a filesystem root: $full"
    }
    if (Test-Path -LiteralPath $full) {
        $item = Get-Item -LiteralPath $full -Force
        if (-not $item.PSIsContainer -or $item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
            throw "$Label must be a real directory, not a file or reparse point: $full"
        }
        return $item.FullName
    }

    # Resolve the nearest existing ancestor so a symlinked parent cannot make
    # an apparently external path land back inside the repository.
    $ancestor = $full
    while (-not (Test-Path -LiteralPath $ancestor)) {
        $next = Split-Path -Parent $ancestor
        if ([string]::IsNullOrWhiteSpace($next) -or $next -eq $ancestor) {
            throw "$Label has no existing parent: $full"
        }
        $ancestor = $next
    }
    $ancestorItem = Get-Item -LiteralPath $ancestor -Force
    if (-not $ancestorItem.PSIsContainer -or
        $ancestorItem.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "$Label has an unsafe parent directory: $ancestor"
    }
    return $full
}

function Test-IsWithin([string]$Path, [string]$Root) {
    $separator = [IO.Path]::DirectorySeparatorChar
    $rootWithSeparator = $Root.TrimEnd('\', '/') + $separator
    return $Path.Equals($Root, [StringComparison]::OrdinalIgnoreCase) -or
        $Path.StartsWith($rootWithSeparator, [StringComparison]::OrdinalIgnoreCase)
}

function Get-Sha256([string]$Path) {
    $stream = $null
    $sha256 = $null
    try {
        $stream = [IO.File]::Open(
            $Path,
            [IO.FileMode]::Open,
            [IO.FileAccess]::Read,
            [IO.FileShare]::Read)
        $sha256 = [Security.Cryptography.SHA256]::Create()
        return ([BitConverter]::ToString($sha256.ComputeHash($stream))).
            Replace('-', '').ToLowerInvariant()
    } finally {
        if ($null -ne $sha256) {
            $sha256.Dispose()
        }
        if ($null -ne $stream) {
            $stream.Dispose()
        }
    }
}

function Assert-MetadataValue($Metadata, [string]$Name, [string]$Expected,
    [string]$Archive) {
    $property = $Metadata.PSObject.Properties[$Name]
    if ($null -eq $property -or [string]$property.Value -ne $Expected) {
        $actual = if ($null -eq $property) { '<missing>' } else { [string]$property.Value }
        throw "Existing ProGuard diagnostics archive has mismatched $Name ($actual; expected $Expected): $Archive"
    }
}

function Assert-ArchiveFile([string]$Path, [string]$Label, [string]$ExpectedHash,
    [string]$Archive) {
    if (-not [IO.File]::Exists($Path)) {
        throw "Existing ProGuard diagnostics archive is missing ${Label}: $Archive"
    }
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Existing ProGuard diagnostics archive contains a reparse-point ${Label}: $Archive"
    }
    $actualHash = Get-Sha256 $Path
    if ($actualHash -ne $ExpectedHash) {
        throw "Existing ProGuard diagnostics archive has a mismatched $Label hash ($actualHash; expected $ExpectedHash): $Archive"
    }
}

function Verify-ExistingArchive([string]$Archive, [string]$ArtifactName,
    [string]$ArtifactHash, [string]$SeedsName, [string]$SeedsHash) {
    if (-not (Test-Path -LiteralPath $Archive -PathType Container)) {
        throw "Private ProGuard diagnostics path collides with a file: $Archive"
    }
    $archiveItem = Get-Item -LiteralPath $Archive -Force
    if ($archiveItem.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Existing ProGuard diagnostics archive is a reparse point: $Archive"
    }
    $metadataPath = Join-Path $Archive 'proguard-diagnostics.json'
    if (-not [IO.File]::Exists($metadataPath)) {
        throw "Existing ProGuard diagnostics archive is missing proguard-diagnostics.json: $Archive"
    }
    $metadataItem = Get-Item -LiteralPath $metadataPath -Force
    if ($metadataItem.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Existing ProGuard diagnostics metadata is a reparse point: $Archive"
    }
    try {
        $metadata = Get-Content -Raw -LiteralPath $metadataPath | ConvertFrom-Json
    } catch {
        throw "Existing ProGuard diagnostics metadata is not valid JSON: $Archive"
    }
    Assert-MetadataValue $metadata 'schemaVersion' '2' $Archive
    Assert-MetadataValue $metadata 'artifactFile' $ArtifactName $Archive
    Assert-MetadataValue $metadata 'artifactSha256' $ArtifactHash $Archive
    Assert-MetadataValue $metadata 'seedsFile' $SeedsName $Archive
    Assert-MetadataValue $metadata 'seedsSha256' $SeedsHash $Archive
    Assert-ArchiveFile (Join-Path $Archive $SeedsName) 'seed file' $SeedsHash $Archive
}

$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$repoRoot = $repoRoot.TrimEnd('\', '/')
$artifact = Resolve-File $ArtifactPath 'Artifact'
$seeds = Resolve-File $SeedsPath 'ProGuard seed file'
$destinationCandidate = [IO.Path]::GetFullPath($DestinationRoot)
if (Test-IsWithin $destinationCandidate $repoRoot) {
    throw "PROGUARD_DIAGNOSTICS_DIR must be outside the repository ($repoRoot): $destinationCandidate"
}
$destination = Resolve-DirectoryPath $DestinationRoot 'PROGUARD_DIAGNOSTICS_DIR'
$destination = $destination.TrimEnd('\', '/')
if (Test-IsWithin $destination $repoRoot) {
    throw "PROGUARD_DIAGNOSTICS_DIR must be outside the repository ($repoRoot): $destination"
}

$artifactName = [IO.Path]::GetFileName($artifact)
$seedsName = [IO.Path]::GetFileName($seeds)
$artifactHash = Get-Sha256 $artifact
$seedsHash = Get-Sha256 $seeds
$archive = Join-Path $destination $artifactHash
if (Test-Path -LiteralPath $archive) {
    Verify-ExistingArchive $archive $artifactName $artifactHash $seedsName $seedsHash
    Write-Host "Reusing matching private ProGuard diagnostics archive: $archive"
    return
}

$staging = Join-Path $destination ('.proguard-diagnostics-' + [Guid]::NewGuid().ToString('N'))
try {
    New-Item -ItemType Directory -Path $staging | Out-Null
    Copy-Item -LiteralPath $seeds -Destination (Join-Path $staging $seedsName)
    $metadata = [ordered]@{
        schemaVersion = 2
        artifactFile = $artifactName
        artifactSha256 = $artifactHash
        seedsFile = $seedsName
        seedsSha256 = $seedsHash
        createdAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
    }
    $metadata | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $staging 'proguard-diagnostics.json') -Encoding utf8
    try {
        Move-Item -LiteralPath $staging -Destination $archive
    } catch {
        # Another wrapper invocation may have won the same SHA-256 archive
        # race. Reuse it only after validating every expected file/hash;
        # otherwise report the collision and never overwrite it.
        if (Test-Path -LiteralPath $archive) {
            Verify-ExistingArchive $archive $artifactName $artifactHash $seedsName $seedsHash
            Write-Host "Reusing matching private ProGuard diagnostics archive after concurrent creation: $archive"
            return
        }
        throw
    }
    $staging = $null
    Write-Host "Archived private ProGuard seeds: $archive"
} finally {
    if ($null -ne $staging -and (Test-Path -LiteralPath $staging)) {
        Remove-Item -LiteralPath $staging -Recurse -Force -ErrorAction SilentlyContinue
    }
}

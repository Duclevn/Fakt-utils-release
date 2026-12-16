[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $DestinationRoot,
    [Parameter(Mandatory = $true)]
    [string] $RepositoryRoot
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Test-IsWithin([string] $Path, [string] $Root) {
    $separator = [IO.Path]::DirectorySeparatorChar
    $rootWithSeparator = $Root.TrimEnd('\', '/') + $separator
    return $Path.Equals($Root, [StringComparison]::OrdinalIgnoreCase) -or
        $Path.StartsWith($rootWithSeparator, [StringComparison]::OrdinalIgnoreCase)
}

function Assert-SafeAncestors([string] $Path, [string] $Label) {
    $cursor = $Path
    while ($true) {
        if (Test-Path -LiteralPath $cursor) {
            $item = Get-Item -LiteralPath $cursor -Force
            if (-not $item.PSIsContainer) {
                throw "$Label is not a directory: $cursor"
            }
            if ($item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
                throw "$Label contains a reparse-point directory: $cursor"
            }
            $parent = Split-Path -Parent $cursor
            if ([string]::IsNullOrWhiteSpace($parent) -or $parent -eq $cursor) {
                return
            }
            $cursor = $parent
            continue
        }

        $parent = Split-Path -Parent $cursor
        if ([string]::IsNullOrWhiteSpace($parent) -or $parent -eq $cursor) {
            throw "$Label has no existing parent: $Path"
        }
        $cursor = $parent
    }
}

if ([string]::IsNullOrWhiteSpace($DestinationRoot)) {
    throw 'PROGUARD_DIAGNOSTICS_DIR is required and must point outside the repository.'
}

$repository = [IO.Path]::GetFullPath($RepositoryRoot).TrimEnd('\', '/')
$destination = [IO.Path]::GetFullPath($DestinationRoot)
if ([IO.Path]::GetPathRoot($destination) -eq $destination) {
    throw "PROGUARD_DIAGNOSTICS_DIR must not be a filesystem root: $destination"
}
if (Test-IsWithin $destination $repository) {
    throw "PROGUARD_DIAGNOSTICS_DIR must be outside the repository ($repository): $destination"
}

Assert-SafeAncestors $destination 'PROGUARD_DIAGNOSTICS_DIR'
if (-not (Test-Path -LiteralPath $destination)) {
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
}

$destinationItem = Get-Item -LiteralPath $destination -Force
if (-not $destinationItem.PSIsContainer) {
    throw "PROGUARD_DIAGNOSTICS_DIR is not a directory: $destination"
}
if ($destinationItem.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
    throw "PROGUARD_DIAGNOSTICS_DIR is a reparse point: $destination"
}
$resolvedDestination = $destinationItem.FullName.TrimEnd('\', '/')
if (Test-IsWithin $resolvedDestination $repository) {
    throw "PROGUARD_DIAGNOSTICS_DIR must be outside the repository ($repository): $resolvedDestination"
}

Write-Host "Private ProGuard diagnostics directory is ready: $resolvedDestination"

# Community 25 Innovation 5. Leave JAVA_HOME and PATH on the Maven JDK.
$ErrorActionPreference = 'Stop'
$platform = switch ("$env:RUNNER_OS-$env:RUNNER_ARCH") {
    'Windows-X64' { 'windows-x64_bin.zip' }
    'Linux-X64'   { 'linux-x64_bin.tar.gz' }
    'macOS-ARM64' { 'macos-aarch64_bin.tar.gz' }
    default { throw 'Unsupported native build platform' }
}
$digests = @{
    'windows-x64_bin.zip' = 'b02c3b162129fa8cbfa7ebd0fcc1ae6eba2fc736bf3bef8e40e5ace3e9d9a0d6'
    'linux-x64_bin.tar.gz' = 'c6438dee6c3ade2220d40b7ccdcad24b512d30e233e61bb4fc70519522de34ef'
    'macos-aarch64_bin.tar.gz' = '54369d4a5931a5a2101c7c52444a4e7e6647a3a4e041335053cda6fd22295e0c'
}
$file = "graalvm-community-jdk-25i5-25.0.5.0.3_$platform"
$archive = Join-Path $env:RUNNER_TEMP $file
$dir = New-Item -ItemType Directory -Path (Join-Path $env:RUNNER_TEMP 'graal')
Invoke-WebRequest "https://github.com/graalvm/graalvm-ce-builds/releases/download/graal-25.5.5.0.3/$file" -OutFile $archive
if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $digests[$platform]) {
    throw "Unexpected digest for $file"
}
tar -xf $archive -C $dir.FullName
if ($LASTEXITCODE) { throw 'Cannot extract GraalVM' }
$tool = if ($IsWindows) { 'native-image.cmd' } else { 'native-image' }
# Linux and macOS also carry lib/svm/bin/native-image; only the one in the JDK's own bin counts.
$tools = @(Get-ChildItem -LiteralPath $dir.FullName -Recurse -File -Filter $tool | Where-Object {
    $_.Directory.Name -eq 'bin' -and (Test-Path -LiteralPath (Join-Path $_.Directory.Parent.FullName 'release'))
})
if ($tools.Count -ne 1) { throw "Expected a single $tool" }
"GRAALVM_HOME=$($tools[0].Directory.Parent.FullName)" >> $env:GITHUB_ENV

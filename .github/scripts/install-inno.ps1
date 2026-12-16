$ErrorActionPreference = 'Stop'
$url = 'https://github.com/jrsoftware/issrc/releases/download/is-7_1_0/innosetup-7.1.0-x64.exe'
$expectedHash = '0362a383ed217d4c4239b5933866dd96d3eb2102737da92f80f6057a4b40df2f'
$installer = Join-Path $env:RUNNER_TEMP 'innosetup-7.1.0-x64.exe'
$installDir = Join-Path $env:ProgramFiles 'Inno Setup 7'
Invoke-WebRequest -Uri $url -OutFile $installer
$actualHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $installer).Hash.ToLowerInvariant()
if ($actualHash -ne $expectedHash) { throw "Inno Setup installer SHA-256 mismatch: $actualHash" }
$process = Start-Process -FilePath $installer -ArgumentList @('/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-', '/ALLUSERS', "/DIR=`"$installDir`"") -WindowStyle Hidden -Wait -PassThru
if ($process.ExitCode -ne 0) { throw "Inno Setup installer exited with code $($process.ExitCode)." }
$compiler = Join-Path $installDir 'ISCC.exe'
if (-not (Test-Path -LiteralPath $compiler)) { throw "Inno Setup compiler was not installed: $compiler" }
"INNO_SETUP_COMPILER=$compiler" >> $env:GITHUB_ENV

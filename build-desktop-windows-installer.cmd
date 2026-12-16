@echo off
setlocal EnableExtensions DisableDelayedExpansion

rem Build the two-file Fakt-utils Windows release from a ProGuard universal
rem JAR prepared by build-desktop-proguard.cmd:
rem   build\fakt-utils-<version>.jar
rem   build\Fakt-utils-<version>-windows-x64-setup.exe
rem The installer ships one GraalVM native-image executable that is both the
rem JavaFX window and the invoice worker ("--job <dir>"), built by
rem build-native-desktop.cmd with the JavaFX DLLs beside it. There is no private
rem Java runtime, no application JAR and no ProGuard step on Windows; the
rem ProGuard universal JAR is a separate release file. Requirements: JDK 25,
rem Inno Setup 7, GraalVM CE 25 (GRAALVM_HOME) and the MSVC C++ build tools with
rem the Windows SDK.

cd /d "%~dp0" || (
  echo ERROR: Cannot open the project directory.
  if not defined NO_PAUSE pause
  exit /b 1
)

rem Public release mode is opt-in. If signing is configured, require the
rem complete pair; a half-configured signing environment is always an error.
if /i "%RELEASE_MODE%"=="1" (
  set "REQUIRE_CLEAN_RELEASE=1"
  set "REQUIRE_SIGNED_RELEASE=1"
)
if defined SIGNTOOL_EXE if not defined SIGN_CERT_SHA1 (
  echo ERROR: SIGNTOOL_EXE is configured but SIGN_CERT_SHA1 is missing.
  if not defined NO_PAUSE pause
  exit /b 1
)
if not defined SIGNTOOL_EXE if defined SIGN_CERT_SHA1 (
  echo ERROR: SIGN_CERT_SHA1 is configured but SIGNTOOL_EXE is missing.
  if not defined NO_PAUSE pause
  exit /b 1
)
if /i "%REQUIRE_SIGNED_RELEASE%"=="1" if not defined SIGNTOOL_EXE (
  echo ERROR: REQUIRE_SIGNED_RELEASE=1 requires SIGNTOOL_EXE and SIGN_CERT_SHA1.
  if not defined NO_PAUSE pause
  exit /b 1
)
if /i "%REQUIRE_CLEAN_RELEASE%"=="1" (
  git rev-parse --is-inside-work-tree >nul 2>&1
  if errorlevel 1 (
    echo ERROR: REQUIRE_CLEAN_RELEASE=1 requires a Git worktree; git is missing or this is not a repository.
    if not defined NO_PAUSE pause
    exit /b 1
  )
  for /f %%S in ('git status --porcelain') do (
    echo ERROR: REQUIRE_CLEAN_RELEASE=1 requires a clean Git worktree.
    if not defined NO_PAUSE pause
    exit /b 1
  )
)

set "JDK25_HOME="

if defined JAVA25_HOME (
  if exist "%JAVA25_HOME%\bin\javac.exe" (
    findstr /r /c:"JAVA_VERSION=.*25\." "%JAVA25_HOME%\release" >nul 2>&1 && set "JDK25_HOME=%JAVA25_HOME%"
  )
)

if not defined JDK25_HOME if defined JAVA_HOME (
  if exist "%JAVA_HOME%\bin\javac.exe" (
    findstr /r /c:"JAVA_VERSION=.*25\." "%JAVA_HOME%\release" >nul 2>&1 && set "JDK25_HOME=%JAVA_HOME%"
  )
)

if not defined JDK25_HOME (
  for /d %%D in ("%ProgramFiles%\Java\jdk-25*") do (
    if not defined JDK25_HOME if exist "%%~fD\bin\javac.exe" set "JDK25_HOME=%%~fD"
  )
)

if not defined JDK25_HOME (
  for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*") do (
    if not defined JDK25_HOME if exist "%%~fD\bin\javac.exe" set "JDK25_HOME=%%~fD"
  )
)

if not defined JDK25_HOME (
  echo ERROR: A full JDK 25 installation was not found.
  echo Set JAVA25_HOME to its installation directory and try again.
  if not defined NO_PAUSE pause
  exit /b 1
)

set "ISCC_EXE="
if defined INNO_SETUP_COMPILER if exist "%INNO_SETUP_COMPILER%" set "ISCC_EXE=%INNO_SETUP_COMPILER%"
if not defined ISCC_EXE if exist "%ProgramFiles%\Inno Setup 7\ISCC.exe" set "ISCC_EXE=%ProgramFiles%\Inno Setup 7\ISCC.exe"
if not defined ISCC_EXE if exist "%ProgramFiles(x86)%\Inno Setup 7\ISCC.exe" set "ISCC_EXE=%ProgramFiles(x86)%\Inno Setup 7\ISCC.exe"
if not defined ISCC_EXE if exist "%LocalAppData%\Programs\Inno Setup 7\ISCC.exe" set "ISCC_EXE=%LocalAppData%\Programs\Inno Setup 7\ISCC.exe"
if not defined ISCC_EXE (
  for /f "delims=" %%I in ('where ISCC.exe 2^>nul') do if not defined ISCC_EXE set "ISCC_EXE=%%~fI"
)

if not defined ISCC_EXE (
  echo ERROR: Inno Setup 7 compiler ^(ISCC.exe^) was not found.
  echo Install it from https://jrsoftware.org/isdl.php or set INNO_SETUP_COMPILER to ISCC.exe.
  if not defined NO_PAUSE pause
  exit /b 1
)

rem INNO_SETUP_COMPILER or PATH may still point to an older side-by-side
rem Inno Setup 6 installation; only the Inno Setup 7 compiler is supported.
"%ISCC_EXE%" /? 2>&1 | findstr /b /c:"Inno Setup 7 Command-Line Compiler" >nul
if errorlevel 1 (
  echo ERROR: %ISCC_EXE% is not the Inno Setup 7 compiler.
  echo Install Inno Setup 7 from https://jrsoftware.org/isdl.php or set INNO_SETUP_COMPILER to its ISCC.exe.
  if not defined NO_PAUSE pause
  exit /b 1
)

set "JAVA_HOME=%JDK25_HOME%"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "PROJECT_VERSION="
for /f "usebackq delims=" %%V in (`call mvnw.cmd -q help:evaluate "-Dexpression=project.version" "-DforceStdout" ^| findstr /r /x "[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*"`) do if not defined PROJECT_VERSION set "PROJECT_VERSION=%%V"
if not defined PROJECT_VERSION (
  echo ERROR: Maven project version could not be resolved.
  if not defined NO_PAUSE pause
  exit /b 1
)

set "BUILD_DIR=%CD%\build"
set "APP_IMAGE_DIR=%CD%\facturx-desktop\target\native-desktop"
set "FINAL_JAR=%BUILD_DIR%\fakt-utils-%PROJECT_VERSION%.jar"
set "OUTPUT_INSTALLER=%BUILD_DIR%\Fakt-utils-%PROJECT_VERSION%-windows-x64-setup.exe"

echo Using JDK 25: %JAVA_HOME%
echo Using Inno Setup: %ISCC_EXE%
echo Resolved Maven project version: %PROJECT_VERSION%
"%JAVA_HOME%\bin\java.exe" -version

echo Validating the ProGuard universal JAR prerequisite...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$jar=[IO.Path]::GetFullPath('%FINAL_JAR%'); $checksum=$jar+'.sha256'; $metadataPath=$jar+'.build.json'; foreach($path in @($jar,$checksum,$metadataPath)){if(-not [IO.File]::Exists($path)){throw ('Required universal release artifact is missing: ' + $path)}; $item=Get-Item -LiteralPath $path -Force; if($item.PSIsContainer -or $item.LinkType){throw ('Required universal release artifact must be a regular file: ' + $path)}}; $expectedArtifact=[IO.Path]::GetFileName($jar); $checksumText=(Get-Content -Raw -LiteralPath $checksum).Trim(); if($checksumText -notmatch '^(?<hash>[0-9A-Fa-f]{64})\s+\*?(?<name>[^\r\n]+?)\s*$'){throw ('Invalid universal JAR checksum sidecar: ' + $checksum)}; $expectedHash=$Matches.hash.ToLowerInvariant(); $checksumArtifact=$Matches.name.Trim(); if($checksumArtifact -ne $expectedArtifact){throw ('Universal JAR checksum names ' + $checksumArtifact + ' instead of ' + $expectedArtifact)}; $stream=[IO.File]::OpenRead($jar); try{$sha=[Security.Cryptography.SHA256]::Create(); try{$actualHash=[BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-','').ToLowerInvariant()}finally{$sha.Dispose()}}finally{$stream.Dispose()}; if($expectedHash -ne $actualHash){throw ('Universal JAR checksum does not match: ' + $jar)}; try{$metadata=Get-Content -Raw -LiteralPath $metadataPath | ConvertFrom-Json}catch{throw ('Invalid universal JAR build metadata: ' + $metadataPath + ' (' + $_.Exception.Message + ')')}; $required=@('version','commit','dirty','artifact','size','sha256'); foreach($property in $required){if(-not ($metadata.PSObject.Properties.Name -contains $property)){throw ('Universal JAR build metadata is missing ' + $property + ': ' + $metadataPath)}}; if([string]$metadata.version -ne '%PROJECT_VERSION%'){throw ('Universal JAR metadata version does not match Maven project version: ' + $metadata.version)}; if([string]$metadata.artifact -ne $expectedArtifact){throw ('Universal JAR metadata artifact does not match ' + $expectedArtifact)}; if([string]$metadata.sha256.ToLowerInvariant() -ne $actualHash){throw ('Universal JAR metadata SHA-256 does not match: ' + $jar)}; if([int64]$metadata.size -ne (Get-Item -LiteralPath $jar).Length){throw ('Universal JAR metadata size does not match: ' + $jar)}; if($metadata.dirty -isnot [bool]){throw ('Universal JAR metadata dirty flag is not boolean: ' + $metadataPath)}; $head=(git rev-parse --verify HEAD).Trim(); if([string]::IsNullOrWhiteSpace($head) -or [string]$metadata.commit -ne $head){throw ('Universal JAR metadata commit does not match the current Git HEAD: ' + $metadata.commit)}; $repoDirty=@(git status --porcelain).Count -gt 0; if([bool]$metadata.dirty -ne $repoDirty){throw ('Universal JAR metadata dirty flag does not match the current Git worktree.')}; Write-Output ('Validated universal JAR, checksum, and build metadata: ' + $jar)"
if errorlevel 1 (
  echo ERROR: The ProGuard universal JAR prerequisite is missing or invalid.
  goto :build_failed
)

rem Remove stale installer outputs and every other build entry, but preserve
rem the validated universal JAR and its two sidecars for the final release.
powershell -NoProfile -ExecutionPolicy Bypass -Command "$root=[IO.Path]::GetFullPath('%BUILD_DIR%').TrimEnd('\','/'); $repo=[IO.Path]::GetFullPath('%CD%').TrimEnd('\','/'); $expected=[IO.Path]::GetFullPath((Join-Path $repo 'build')).TrimEnd('\','/'); $preserve=@('fakt-utils-%PROJECT_VERSION%.jar','fakt-utils-%PROJECT_VERSION%.jar.sha256','fakt-utils-%PROJECT_VERSION%.jar.build.json'); if(-not $root.Equals($expected,[StringComparison]::OrdinalIgnoreCase)){throw ('Refusing to clean unexpected build path: ' + $root)}; if(-not (Test-Path -LiteralPath $root)){New-Item -ItemType Directory -Path $root -Force | Out-Null}; $rootItem=Get-Item -LiteralPath $root -Force; if(-not $rootItem.PSIsContainer -or $rootItem.LinkType){throw ('Refusing to clean a file, symbolic link, or junction: ' + $root)}; Get-ChildItem -LiteralPath $root -Force | ForEach-Object { if($_.Name -in $preserve){if($_.PSIsContainer -or $_.LinkType){throw ('Preserved release artifact is not a regular file: ' + $_.FullName)}} else {if($_.LinkType){throw ('Refusing to remove a symbolic link or junction from build: ' + $_.FullName)}; Remove-Item -LiteralPath $_.FullName -Recurse -Force} }; foreach($name in $preserve){$path=Join-Path $root $name; if(-not [IO.File]::Exists($path)){throw ('Preserved universal release artifact disappeared: ' + $path)}}"
if errorlevel 1 (
  echo ERROR: Could not clean stale build contents safely.
  goto :build_failed
)

echo Removing previous Maven output...
call mvnw.cmd clean
if errorlevel 1 goto :build_failed
for /d /r %%D in (target) do if exist "%%~fD" (
  echo ERROR: Maven clean reported success but generated target directories remain before the build.
  goto :build_failed
)

rem The installer ships one GraalVM native-image executable for the window and every worker
rem operation, with the JavaFX DLLs, the emitted JDK shim DLLs and the JDK 25 trust store beside
rem it. build-native-desktop.cmd compiles it from the original shaded JAR (a default-profile
rem Maven build), checks the JavaFX DLL version, links the icon, version info and manifest, and
rem smoke-tests the result. GRAALVM_HOME must name a GraalVM JDK 25 and the MSVC build tools with
rem the Windows SDK must be installed.
echo Building the native desktop...
setlocal
set "NO_PAUSE=1"
set "JAVA25_HOME=%JDK25_HOME%"
set "NATIVE_DESKTOP_OUT=%APP_IMAGE_DIR%"
call "%CD%\build-native-desktop.cmd"
set "NATIVE_BUILD_EXIT=%ERRORLEVEL%"
endlocal & set "NATIVE_BUILD_EXIT=%NATIVE_BUILD_EXIT%"
if not "%NATIVE_BUILD_EXIT%"=="0" (
  echo ERROR: The native desktop could not be built.
  goto :build_failed
)
for %%N in (Fakt-utils.exe cacerts javafx\glass.dll) do if not exist "%APP_IMAGE_DIR%\%%N" (
  echo ERROR: The application folder lacks %%N.
  goto :build_failed
)

rem Sign the executable, the two shim DLLs native-image generates and the OpenJFX DLLs (none of
rem them carries a signature; the other DLLs are signed JDK libraries) before Inno Setup packs
rem them, so that SmartScreen and endpoint protection see signed files; the smoke test below then
rem runs the signed executable.
if defined SIGNTOOL_EXE if defined SIGN_CERT_SHA1 (
  if not exist "%SIGNTOOL_EXE%" (
    echo ERROR: SIGNTOOL_EXE does not point to signtool.exe.
    goto :build_failed
  )
  echo Signing the application binaries...
  powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\native-desktop\sign-native-desktop.ps1" -SignTool "%SIGNTOOL_EXE%" -CertificateSha1 "%SIGN_CERT_SHA1%" -Directory "%APP_IMAGE_DIR%"
  if errorlevel 1 goto :build_failed
)
echo Smoke-testing the application folder...
powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\native-desktop\smoke-image.ps1" -Directory "%APP_IMAGE_DIR%"
if errorlevel 1 goto :build_failed

echo Creating the Windows installer with Inno Setup...
"%ISCC_EXE%" /Qp /DAppVersion=%PROJECT_VERSION% /DSourceDir="%APP_IMAGE_DIR%" /DOutputDir="%BUILD_DIR%" installer\windows\peppol-utils.iss
if errorlevel 1 goto :build_failed

if not exist "%OUTPUT_INSTALLER%" (
  echo ERROR: Inno Setup did not produce the installer.
  goto :build_failed
)

set "SIGNED=false"
if defined SIGNTOOL_EXE if defined SIGN_CERT_SHA1 (
  if not exist "%SIGNTOOL_EXE%" (
    echo ERROR: SIGNTOOL_EXE does not point to signtool.exe.
    goto :build_failed
  )
  echo Signing the installer...
  "%SIGNTOOL_EXE%" sign /sha1 "%SIGN_CERT_SHA1%" /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 "%OUTPUT_INSTALLER%"
  if errorlevel 1 goto :build_failed
  "%SIGNTOOL_EXE%" verify /pa /v "%OUTPUT_INSTALLER%"
  if errorlevel 1 goto :build_failed
  set "SIGNED=true"
) else (
  echo WARNING: Installer is unsigned. Set REQUIRE_SIGNED_RELEASE=1 for a public release.
)

echo Creating and verifying SHA-256/build metadata sidecars...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$path='%OUTPUT_INSTALLER%'; $stream=[IO.File]::OpenRead($path); try{$sha=[Security.Cryptography.SHA256]::Create(); try{$hash=[BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-','').ToLowerInvariant()}finally{$sha.Dispose()}}finally{$stream.Dispose()}; Set-Content -NoNewline -Encoding ascii -LiteralPath ($path + '.sha256') -Value ($hash + ' *' + [IO.Path]::GetFileName($path)); $metadata=[ordered]@{version='%PROJECT_VERSION%';commit=(git rev-parse HEAD).Trim();dirty=((git status --porcelain).Length -ne 0);releaseMode=('%RELEASE_MODE%' -eq '1');artifact=[IO.Path]::GetFileName($path);size=(Get-Item -LiteralPath $path).Length;sha256=$hash;authenticodeSigned=('%SIGNED%' -eq 'true')}; $metadata | ConvertTo-Json | Set-Content -Encoding utf8 -LiteralPath ($path + '.build.json'); if((Get-Content -Raw -LiteralPath ($path + '.sha256')).Split(' ')[0] -ne $hash){throw ('SHA-256 verification failed: ' + $path)}"
if errorlevel 1 goto :build_failed

rem Optional: keep a copy of the application folder for smoke tests, because running the
rem installer would replace a real installation that shares its AppId.
if defined KEEP_APP_IMAGE_DIR (
  if exist "%KEEP_APP_IMAGE_DIR%\" (
    echo ERROR: KEEP_APP_IMAGE_DIR already exists: %KEEP_APP_IMAGE_DIR%
    goto :build_failed
  )
  xcopy "%APP_IMAGE_DIR%" "%KEEP_APP_IMAGE_DIR%\" /E /I /Q >nul
  if errorlevel 1 (
    echo ERROR: Could not copy the application image to %KEEP_APP_IMAGE_DIR%.
    goto :build_failed
  )
  echo Kept the application image: %KEEP_APP_IMAGE_DIR%
)

echo Reused ProGuard universal JAR: %FINAL_JAR%
echo Saved Windows installer: %OUTPUT_INSTALLER%
goto :cleanup

:build_failed
set "BUILD_EXIT_CODE=%ERRORLEVEL%"
if "%BUILD_EXIT_CODE%"=="0" set "BUILD_EXIT_CODE=1"
echo FAILED: Windows installer packaging did not complete.
goto :cleanup

:cleanup
echo Cleaning generated Maven files...
call mvnw.cmd clean
set "CLEAN_EXIT_CODE=%ERRORLEVEL%"
if not "%CLEAN_EXIT_CODE%"=="0" (
  echo ERROR: Maven clean exited with code %CLEAN_EXIT_CODE%.
  if not defined BUILD_EXIT_CODE set "BUILD_EXIT_CODE=%CLEAN_EXIT_CODE%"
)

set "TARGET_REMAINS="
for %%D in ("facturx-core\target" "facturx-cli\target" "facturx-desktop\target") do if exist "%%~fD" set "TARGET_REMAINS=1"
if defined TARGET_REMAINS (
  echo ERROR: Generated target directories remain after cleanup.
  if not defined BUILD_EXIT_CODE set "BUILD_EXIT_CODE=1"
)

if not defined BUILD_EXIT_CODE (
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$root=[IO.Path]::GetFullPath('%BUILD_DIR%').TrimEnd('\','/'); $expected=@('fakt-utils-%PROJECT_VERSION%.jar','fakt-utils-%PROJECT_VERSION%.jar.sha256','fakt-utils-%PROJECT_VERSION%.jar.build.json','Fakt-utils-%PROJECT_VERSION%-windows-x64-setup.exe','Fakt-utils-%PROJECT_VERSION%-windows-x64-setup.exe.sha256','Fakt-utils-%PROJECT_VERSION%-windows-x64-setup.exe.build.json'); if(-not (Test-Path -LiteralPath $root -PathType Container)){throw 'build directory is missing.'}; $items=@(Get-ChildItem -LiteralPath $root -Force); if($items.Count -ne $expected.Count){throw ('build must contain exactly six release files; found ' + $items.Count + ': ' + (($items | ForEach-Object Name) -join ', '))}; $unexpected=@($items | Where-Object {$_.PSIsContainer -or $_.LinkType -or $_.Name -notin $expected}); if($unexpected.Count -gt 0){throw ('build contains unexpected directories, links, or files: ' + (($unexpected | ForEach-Object Name) -join ', '))}; foreach($name in $expected){$path=Join-Path $root $name; if(-not [IO.File]::Exists($path)){throw ('Expected release file is missing: ' + $path)}}"
  if errorlevel 1 (
    echo ERROR: The build directory does not contain exactly six release files.
    set "BUILD_EXIT_CODE=1"
  )
)

if defined BUILD_EXIT_CODE (
  if not defined NO_PAUSE pause
  exit /b %BUILD_EXIT_CODE%
)

echo SUCCESS: build contains exactly six release files: the ProGuard universal JAR and Windows installer with verified sidecars.
if not defined NO_PAUSE pause
exit /b 0

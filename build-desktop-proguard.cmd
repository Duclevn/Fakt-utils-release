@echo off
setlocal EnableExtensions DisableDelayedExpansion

rem Build the universal desktop distribution with ProGuard using JDK 25.
rem Optional: set JAVA25_HOME to a custom JDK 25 installation directory.

cd /d "%~dp0" || (
  echo ERROR: Cannot open the project directory.
  if not defined NO_PAUSE pause
  exit /b 1
)

rem ProGuard seeds are private shrinking diagnostics. Use a per-user
rem destination by default, or preserve an explicit destination override.
if not defined PROGUARD_DIAGNOSTICS_DIR (
  if not defined LOCALAPPDATA (
    echo ERROR: LOCALAPPDATA is not set; cannot establish the default diagnostics directory.
    echo       Set PROGUARD_DIAGNOSTICS_DIR to a private directory outside the repository.
    if not defined NO_PAUSE pause
    exit /b 1
  )
  if not exist "%LOCALAPPDATA%\" (
    echo ERROR: LOCALAPPDATA does not point to an existing directory: %LOCALAPPDATA%
    echo       Set PROGUARD_DIAGNOSTICS_DIR to a private directory outside the repository.
    if not defined NO_PAUSE pause
    exit /b 1
  )
  set "PROGUARD_DIAGNOSTICS_DIR=%LOCALAPPDATA%\Peppol-utils\proguard-diagnostics"
  echo PROGUARD_DIAGNOSTICS_DIR was not set; using the per-user default:
  echo   %LOCALAPPDATA%\Peppol-utils\proguard-diagnostics
)

powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\prepare-proguard-diagnostics.ps1" -DestinationRoot "%PROGUARD_DIAGNOSTICS_DIR%" -RepositoryRoot "%CD%"
if errorlevel 1 (
  echo ERROR: Could not establish a safe private ProGuard diagnostics directory.
  echo       The path must be a real directory outside the repository and its build/target directories.
  echo       Resolved path: %PROGUARD_DIAGNOSTICS_DIR%
  if not defined NO_PAUSE pause
  exit /b 1
)

rem Development builds may use a dirty worktree. The generated metadata records
rem its dirty state. Set REQUIRE_CLEAN_RELEASE=1 for a release-only guard.
if /i "%REQUIRE_CLEAN_RELEASE%"=="1" (
  git rev-parse --is-inside-work-tree >nul 2>&1
  if errorlevel 1 (
    echo ERROR: This build requires a Git worktree; git is missing or this is not a repository.
    if not defined NO_PAUSE pause
    exit /b 1
  )
  for /f %%S in ('git status --porcelain') do (
    echo ERROR: This build requires a clean Git worktree.
    if not defined NO_PAUSE pause
    exit /b 1
  )
)

set "JDK25_HOME="

if defined JAVA25_HOME (
  if exist "%JAVA25_HOME%\bin\java.exe" (
    findstr /r /c:"JAVA_VERSION=.*25\." "%JAVA25_HOME%\release" >nul 2>&1 && set "JDK25_HOME=%JAVA25_HOME%"
  )
)

if not defined JDK25_HOME if defined JAVA_HOME (
  if exist "%JAVA_HOME%\bin\java.exe" (
    findstr /r /c:"JAVA_VERSION=.*25\." "%JAVA_HOME%\release" >nul 2>&1 && set "JDK25_HOME=%JAVA_HOME%"
  )
)

if not defined JDK25_HOME (
  for /d %%D in ("%ProgramFiles%\Java\jdk-25*") do (
    if not defined JDK25_HOME if exist "%%~fD\bin\java.exe" set "JDK25_HOME=%%~fD"
  )
)

if not defined JDK25_HOME (
  for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*") do (
    if not defined JDK25_HOME if exist "%%~fD\bin\java.exe" set "JDK25_HOME=%%~fD"
  )
)

if not defined JDK25_HOME (
  echo ERROR: A JDK 25 installation was not found.
  echo.
  echo Install JDK 25, or set JAVA25_HOME to its installation directory, for example:
  echo   setx JAVA25_HOME "C:\Program Files\Java\jdk-25"
  echo.
  echo The ProGuard build is verified only with JDK 25.
  if not defined NO_PAUSE pause
  exit /b 1
)

set "JAVA_HOME=%JDK25_HOME%"
set "PATH=%JAVA_HOME%\bin;%PATH%"

echo Using JDK 25: %JAVA_HOME%
java -version
set "PROJECT_VERSION="
for /f "usebackq delims=" %%V in (`call mvnw.cmd -q help:evaluate "-Dexpression=project.version" "-DforceStdout" ^| findstr /r /x "[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*"`) do if not defined PROJECT_VERSION set "PROJECT_VERSION=%%V"
if not defined PROJECT_VERSION (
  echo ERROR: Maven project version could not be resolved.
  if not defined NO_PAUSE pause
  exit /b 1
)
echo Resolved Maven project version: %PROJECT_VERSION%
echo.
echo Removing any previous generated Maven files...
call mvnw.cmd clean
if errorlevel 1 (
  echo FAILED: Maven could not clean previous generated files.
  if not defined NO_PAUSE pause
  exit /b 1
)
set "TARGET_REMAINS="
for /d /r %%D in (target) do if exist "%%~fD" set "TARGET_REMAINS=1"
if defined TARGET_REMAINS (
  echo FAILED: Maven clean reported success but generated target directories remain before the build.
  if not defined NO_PAUSE pause
  exit /b 1
)

echo.
echo Building the shrunk universal desktop JAR...
call mvnw.cmd -pl facturx-desktop -am package -Puniversal,proguard
set "BUILD_EXIT_CODE=%ERRORLEVEL%"

echo.
if not "%BUILD_EXIT_CODE%"=="0" (
  echo FAILED: Maven exited with code %BUILD_EXIT_CODE%.
  if not defined NO_PAUSE pause
  exit /b %BUILD_EXIT_CODE%
)

set "OUTPUT_JAR="
set "OUTPUT_FILENAME="
for %%F in ("facturx-desktop\target\fakt-utils-*-universal-obfuscated.jar") do (
  if exist "%%~fF" (
    set "OUTPUT_JAR=%%~fF"
    set "OUTPUT_FILENAME=%%~nxF"
  )
)

if not defined OUTPUT_JAR (
  echo FAILED: Maven completed, but the shrunk universal desktop JAR was not found.
  if not defined NO_PAUSE pause
  exit /b 1
)
set "SEEDS_FILENAME=%OUTPUT_FILENAME:.jar=-seeds.txt%"
set "SEEDS_PATH=%CD%\facturx-desktop\target\%SEEDS_FILENAME%"

if not exist build mkdir build
set "BUILD_FILENAME=%OUTPUT_FILENAME:-universal-obfuscated=%"
set "LEGACY_OUTPUT_FILENAME=%OUTPUT_FILENAME:-universal=%"
for %%F in ("build\%OUTPUT_FILENAME%" "build\%LEGACY_OUTPUT_FILENAME%") do (
  if exist "%%~fF" (
    echo Removing stale release JAR: %%~fF
    del /Q "%%~fF"
    if exist "%%~fF" (
      echo FAILED: Could not remove stale release JAR: %%~fF
      if not defined NO_PAUSE pause
      exit /b 1
    )
  )
)
if exist "build\%BUILD_FILENAME%" (
  echo Replacing the previous release JAR: build\%BUILD_FILENAME%
)
move /Y "%OUTPUT_JAR%" "build\%BUILD_FILENAME%" >nul
if errorlevel 1 (
  echo FAILED: Could not move the shrunk JAR into the build directory.
  if not defined NO_PAUSE pause
  exit /b 1
)

set "FINAL_JAR=%CD%\build\%BUILD_FILENAME%"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$stream=[IO.File]::OpenRead('%FINAL_JAR%'); try { $sha=[Security.Cryptography.SHA256]::Create(); try { $hash=[BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-','').ToLowerInvariant() } finally { $sha.Dispose() } } finally { $stream.Dispose() }; Set-Content -NoNewline -Encoding ascii -LiteralPath '%FINAL_JAR%.sha256' -Value ($hash + ' *' + [IO.Path]::GetFileName('%FINAL_JAR%')); $jdkVersion=((Get-Content -LiteralPath '%JAVA_HOME%\release' | Where-Object { $_ -like 'JAVA_VERSION=*' } | Select-Object -First 1) -replace '^JAVA_VERSION=', ''); $metadata=[ordered]@{version='%PROJECT_VERSION%';commit=(git rev-parse HEAD).Trim(); dirty=((git status --porcelain).Length -ne 0); jdk=('java version ' + $jdkVersion); maven=(.\mvnw.cmd -v | Select-Object -First 1); artifact=[IO.Path]::GetFileName('%FINAL_JAR%'); size=(Get-Item -LiteralPath '%FINAL_JAR%').Length; sha256=$hash}; $metadata | ConvertTo-Json | Set-Content -Encoding utf8 -LiteralPath '%FINAL_JAR%.build.json'; $expected=(Get-Content -Raw '%FINAL_JAR%.sha256').Split(' ')[0]; if ($expected -ne $hash) { throw 'SHA-256 verification failed' }"
if errorlevel 1 (
  echo FAILED: Could not create and verify release checksum/build metadata.
  if not defined NO_PAUSE pause
  exit /b 1
)

echo Archiving private ProGuard seeds before cleanup...
powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\archive-proguard-diagnostics.ps1" -ArtifactPath "%FINAL_JAR%" -SeedsPath "%SEEDS_PATH%" -DestinationRoot "%PROGUARD_DIAGNOSTICS_DIR%"
if errorlevel 1 (
  echo FAILED: ProGuard seeds were not archived; refusing to continue to cleanup.
  if not defined NO_PAUSE pause
  exit /b 1
)

echo Running offline smoke checks against the final shrunk artifact...
powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\cli-package-smoke.ps1" -JarPath "%FINAL_JAR%"
if errorlevel 1 (
  echo FAILED: The command line of the shrunk artifact does not work.
  if not defined NO_PAUSE pause
  exit /b 1
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%CD%\tools\protected-artifact-smoke.ps1" -JarPath "%FINAL_JAR%"
if errorlevel 1 (
  echo FAILED: Shrunk artifact smoke checks failed.
  if not defined NO_PAUSE pause
  exit /b 1
)

echo Saved: build\%BUILD_FILENAME%
echo Checksum: build\%BUILD_FILENAME%.sha256
echo Build metadata: build\%BUILD_FILENAME%.build.json
echo Cleaning generated Maven files...
call mvnw.cmd clean
set "CLEAN_EXIT_CODE=%ERRORLEVEL%"

echo.
if "%CLEAN_EXIT_CODE%"=="0" (
  for /d /r %%D in (target) do if exist "%%~fD" set "TARGET_REMAINS=1"
  if defined TARGET_REMAINS (
    echo FAILED: Maven reported success but generated target directories remain.
    set "CLEAN_EXIT_CODE=1"
  ) else (
    echo SUCCESS: The final universal JAR, checksum, and metadata are in build\ and all Maven target directories were removed.
  )
) else (
  echo FAILED: The JAR was saved to build\, but Maven clean exited with code %CLEAN_EXIT_CODE%.
)

if not defined NO_PAUSE pause
exit /b %CLEAN_EXIT_CODE%

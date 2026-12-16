@echo off
setlocal EnableExtensions DisableDelayedExpansion

rem Build the GraalVM native-image desktop of the Windows installer (Windows x64): one
rem executable that is both the JavaFX window and the invoice worker ("--job <dir>").
rem   <NATIVE_DESKTOP_OUT>\Fakt-utils.exe   the desktop; the worker with "--job <dir>"
rem   <NATIVE_DESKTOP_OUT>\javafx\*.dll        JavaFX Windows DLLs, same version as the compiled classes
rem   <NATIVE_DESKTOP_OUT>\*.dll               JDK libraries the image loads at run time
rem   <NATIVE_DESKTOP_OUT>\cacerts             JDK trust store for the Peppol lookup TLS
rem   <NATIVE_DESKTOP_OUT>\LICENSE and NOTICE   Apache License 2.0 and attribution
rem   <NATIVE_DESKTOP_OUT>\THIRD-PARTY-NOTICES.txt   licenses of the bundled components (legal\)
rem The image is compiled from the original shaded desktop JAR; it never touches the shrunk
rem universal JAR. See facturx-desktop\native-desktop\README.md.
rem
rem Environment:
rem   GRAALVM_HOME             GraalVM JDK 25 with native-image (or set JAVA_HOME to it)
rem   JAVA_HOME / JAVA25_HOME  JDK 25 for Maven and the trust store (when the JAR is built here)
rem   NATIVE_DESKTOP_JAR       prebuilt original shaded desktop JAR (otherwise built with Maven)
rem   NATIVE_DESKTOP_OUT       output directory (default facturx-desktop\target\native-desktop)
rem   NATIVE_DESKTOP_CACERTS   trust store to ship (default: lib\security\cacerts of the JDK 25)
rem   NATIVE_DESKTOP_EXTRA_ARGS additional native-image arguments (diagnostic builds)
rem   VCVARS64                 vcvars64.bat, when the MSVC build tools are not found automatically
rem   NO_PAUSE                 skip the final pause
rem Takes about a minute and peaks near 13 GB of memory: never run two native builds at once.

cd /d "%~dp0" || (
  echo ERROR: Cannot open the project directory.
  exit /b 1
)
set "ROOT=%CD%"
set "WORKER_DIR=%ROOT%\facturx-desktop\native-worker"
set "DESKTOP_DIR=%ROOT%\facturx-desktop\native-desktop"
if not defined NATIVE_DESKTOP_OUT set "NATIVE_DESKTOP_OUT=%ROOT%\facturx-desktop\target\native-desktop"
set "WORK=%ROOT%\facturx-desktop\target\native-desktop-work"

set "GRAAL="
if defined GRAALVM_HOME if exist "%GRAALVM_HOME%\bin\native-image.cmd" set "GRAAL=%GRAALVM_HOME%"
if not defined GRAAL if defined JAVA_HOME if exist "%JAVA_HOME%\bin\native-image.cmd" set "GRAAL=%JAVA_HOME%"
if not defined GRAAL (
  echo ERROR: GraalVM JDK 25 with native-image was not found. Set GRAALVM_HOME to its directory.
  goto :failed
)
"%GRAAL%\bin\java.exe" -version 2>&1 | findstr /r /c:"version..25\." >nul
if errorlevel 1 (
  echo ERROR: %GRAAL% is not a GraalVM JDK 25 installation.
  goto :failed
)

rem cl.exe alone is not enough: the compiler also needs the INCLUDE and LIB variables that
rem vcvars64.bat sets, so run it unless a developer prompt already did.
if not defined VSCMD_VER call :find_msvc
where cl.exe >nul 2>&1
if errorlevel 1 (
  echo ERROR: The MSVC build tools ^(cl.exe^) were not found. Install the Visual Studio C++ build
  echo        tools or set VCVARS64 to the full path of vcvars64.bat.
  goto :failed
)
where rc.exe >nul 2>&1
if errorlevel 1 (
  echo ERROR: rc.exe ^(Windows SDK^) was not found; install the Windows SDK with the C++ build tools.
  goto :failed
)

rem The exact JAR of this project version: a leftover JAR of another version is never picked.
call "%ROOT%\tools\project-version.cmd"
if errorlevel 1 goto :failed
set "JAR="
if defined NATIVE_DESKTOP_JAR set "JAR=%NATIVE_DESKTOP_JAR%"
if not defined JAR (
  call :select_jdk
  if errorlevel 1 goto :failed
  echo Building the original shaded desktop JAR...
  call "%ROOT%\mvnw.cmd" -q -pl facturx-desktop -am -DskipTests package
  if errorlevel 1 goto :failed
  if exist "%ROOT%\facturx-desktop\target\fakt-utils-%PROJECT_VERSION%.jar" set "JAR=%ROOT%\facturx-desktop\target\fakt-utils-%PROJECT_VERSION%.jar"
)
if not defined JAR (
  echo ERROR: The shaded desktop JAR was not found.
  goto :failed
)
if not exist "%JAR%" (
  echo ERROR: %JAR% does not exist.
  goto :failed
)

set "VERSION="
for %%F in ("%JAR%") do set "JAR_NAME=%%~nF"
for /f "tokens=1,2,3 delims=-" %%A in ("%JAR_NAME%") do set "VERSION=%%C"
echo %VERSION%| findstr /r /x "[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*" >nul
if errorlevel 1 (
  echo ERROR: The version could not be read from the JAR name %JAR_NAME%.
  goto :failed
)

if defined NATIVE_DESKTOP_CACERTS if not exist "%NATIVE_DESKTOP_CACERTS%" (
  echo ERROR: NATIVE_DESKTOP_CACERTS names a file that does not exist: %NATIVE_DESKTOP_CACERTS%
  goto :failed
)
set "CACERTS=%NATIVE_DESKTOP_CACERTS%"
if not defined CACERTS if defined JAVA25_HOME set "CACERTS=%JAVA25_HOME%\lib\security\cacerts"
if not defined CACERTS if defined JAVA_HOME set "CACERTS=%JAVA_HOME%\lib\security\cacerts"
if not exist "%CACERTS%" set "CACERTS=%GRAAL%\lib\security\cacerts"
if not exist "%CACERTS%" (
  echo ERROR: No cacerts trust store found. Set NATIVE_DESKTOP_CACERTS.
  goto :failed
)

if exist "%WORK%" rmdir /s /q "%WORK%"
mkdir "%WORK%" || goto :failed
if exist "%NATIVE_DESKTOP_OUT%" call :clear_output "%NATIVE_DESKTOP_OUT%" "%ROOT%\facturx-desktop\target\native-desktop" Fakt-utils.exe || goto :failed
mkdir "%NATIVE_DESKTOP_OUT%" || goto :failed

echo Compiling the icon, version info and manifest resources...
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%\tools\native-desktop\make-resources.ps1" -Version "%VERSION%" -OutDirectory "%WORK%\resources"
if errorlevel 1 goto :failed
echo Staging the JavaFX DLLs...
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%\tools\native-desktop\stage-javafx.ps1" -Jar "%JAR%" -OutDirectory "%WORK%\javafx" -Pom "%ROOT%\pom.xml"
if errorlevel 1 goto :failed

set "METADATA=%WORKER_DIR%\metadata\generated,%WORKER_DIR%\metadata\manual,%DESKTOP_DIR%\metadata\generated,%DESKTOP_DIR%\metadata\manual"
echo Using GraalVM: %GRAAL%
echo Compiling %JAR%
call "%GRAAL%\bin\native-image.cmd" "@%WORKER_DIR%\native-image.args" "@%DESKTOP_DIR%\native-image.args" -march=compatibility "-H:ConfigurationFileDirectories=%METADATA%" "-H:NativeLinkerOption=%WORK%\resources\peppol-utils.res" %NATIVE_DESKTOP_EXTRA_ARGS% -cp "%JAR%" -o "%NATIVE_DESKTOP_OUT%\Fakt-utils" com.facturxutils.desktop.NativeDesktopMain
if errorlevel 1 goto :failed

rem The window has no console. The worker role still reads and writes the pipes its parent
rem passes in, so a missing job below must still end with exit code 2.
editbin /nologo /SUBSYSTEM:WINDOWS "%NATIVE_DESKTOP_OUT%\Fakt-utils.exe"
if errorlevel 1 goto :failed

mkdir "%NATIVE_DESKTOP_OUT%\javafx" || goto :failed
copy /Y "%WORK%\javafx\*.dll" "%NATIVE_DESKTOP_OUT%\javafx\" >nul || goto :failed
copy /Y "%CACERTS%" "%NATIVE_DESKTOP_OUT%\cacerts" >nul || goto :failed
copy /Y "%ROOT%\LICENSE" "%NATIVE_DESKTOP_OUT%\LICENSE" >nul || goto :failed
copy /Y "%ROOT%\NOTICE" "%NATIVE_DESKTOP_OUT%\NOTICE" >nul || goto :failed
copy /Y "%ROOT%\legal\THIRD-PARTY-NOTICES.txt" "%NATIVE_DESKTOP_OUT%\THIRD-PARTY-NOTICES.txt" >nul || goto :failed

powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%\tools\native-desktop\smoke-image.ps1" -Directory "%NATIVE_DESKTOP_OUT%"
if errorlevel 1 (
  echo ERROR: The native desktop smoke checks failed.
  goto :failed
)

echo SUCCESS: native desktop built in %NATIVE_DESKTOP_OUT%
if not defined NO_PAUSE pause
exit /b 0

:select_jdk
rem Maven must run on JDK 25 and never on GraalVM; the shared helper decides.
call "%ROOT%\tools\select-maven-jdk.cmd" ", or set NATIVE_DESKTOP_JAR to a built JAR"
exit /b %ERRORLEVEL%

:find_msvc
set "VCVARS="
if defined VCVARS64 if exist "%VCVARS64%" set "VCVARS=%VCVARS64%"
if not defined VCVARS call :vswhere
if defined VCVARS call "%VCVARS%" >nul
exit /b 0

:vswhere
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
if not exist "%VSWHERE%" exit /b 0
for /f "usebackq delims=" %%I in (`"%VSWHERE%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do (
  if exist "%%I\VC\Auxiliary\Build\vcvars64.bat" set "VCVARS=%%I\VC\Auxiliary\Build\vcvars64.bat"
)
exit /b 0

:clear_output
rem NATIVE_*_OUT may name any folder: delete only the default one, an empty one or an earlier build (%3 in it).
if /i "%~f1"=="%~f2" goto :clear_output_delete
if exist "%~1\%~3" goto :clear_output_delete
dir /b /a "%~1" 2>nul | findstr "^" >nul && (
  echo ERROR: %~1 is not empty and holds no earlier build. Choose a new or empty output folder.
  exit /b 1
)
:clear_output_delete
rmdir /s /q "%~1"
exit /b 0

:failed
echo FAILED: the native desktop was not built.
if not defined NO_PAUSE pause
exit /b 1

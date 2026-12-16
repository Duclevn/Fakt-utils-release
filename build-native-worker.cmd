@echo off
setlocal EnableExtensions DisableDelayedExpansion

rem Build the GraalVM native-image invoice worker (Windows x64):
rem   <NATIVE_WORKER_OUT>\peppol-utils-worker.exe  the worker (one-shot, "--job <dir>")
rem   <NATIVE_WORKER_OUT>\*.dll                      JDK libraries the image loads at run time
rem   <NATIVE_WORKER_OUT>\cacerts                    JDK trust store for Peppol TLS
rem The worker is compiled from the original shaded desktop JAR; it never touches the
rem ProGuard universal JAR. See facturx-desktop\native-worker\README.md.
rem
rem Environment:
rem   GRAALVM_HOME            GraalVM JDK 25 with native-image (or set JAVA_HOME to it)
rem   JAVA_HOME / JAVA25_HOME JDK 25 for Maven and the trust store (when the JAR is built here)
rem   NATIVE_WORKER_JAR       prebuilt original shaded desktop JAR (otherwise built with Maven)
rem   NATIVE_WORKER_OUT       output directory (default facturx-desktop\target\native-worker)
rem   NATIVE_WORKER_CACERTS   trust store to ship (default: lib\security\cacerts of the JDK 25)
rem   NATIVE_WORKER_EXTRA_ARGS additional native-image arguments (diagnostic builds)
rem   VCVARS64                vcvars64.bat, when the MSVC build tools are not found automatically
rem   NO_PAUSE                skip the final pause

cd /d "%~dp0" || (
  echo ERROR: Cannot open the project directory.
  exit /b 1
)
set "ROOT=%CD%"
set "NATIVE_DIR=%ROOT%\facturx-desktop\native-worker"
if not defined NATIVE_WORKER_OUT set "NATIVE_WORKER_OUT=%ROOT%\facturx-desktop\target\native-worker"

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

rem The exact JAR of this project version: a leftover JAR of another version is never picked.
call "%ROOT%\tools\project-version.cmd"
if errorlevel 1 goto :failed
set "JAR="
if defined NATIVE_WORKER_JAR set "JAR=%NATIVE_WORKER_JAR%"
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

if defined NATIVE_WORKER_CACERTS if not exist "%NATIVE_WORKER_CACERTS%" (
  echo ERROR: NATIVE_WORKER_CACERTS names a file that does not exist: %NATIVE_WORKER_CACERTS%
  goto :failed
)
set "CACERTS=%NATIVE_WORKER_CACERTS%"
if not defined CACERTS if defined JAVA25_HOME set "CACERTS=%JAVA25_HOME%\lib\security\cacerts"
if not defined CACERTS if defined JAVA_HOME set "CACERTS=%JAVA_HOME%\lib\security\cacerts"
if not exist "%CACERTS%" set "CACERTS=%GRAAL%\lib\security\cacerts"
if not exist "%CACERTS%" (
  echo ERROR: No cacerts trust store found. Set NATIVE_WORKER_CACERTS.
  goto :failed
)

if exist "%NATIVE_WORKER_OUT%" call :clear_output "%NATIVE_WORKER_OUT%" "%ROOT%\facturx-desktop\target\native-worker" peppol-utils-worker.exe || goto :failed
mkdir "%NATIVE_WORKER_OUT%" || goto :failed

echo Using GraalVM: %GRAAL%
echo Compiling %JAR%
call "%GRAAL%\bin\native-image.cmd" "@%NATIVE_DIR%\native-image.args" -march=compatibility "-H:ConfigurationFileDirectories=%NATIVE_DIR%\metadata\generated,%NATIVE_DIR%\metadata\manual" %NATIVE_WORKER_EXTRA_ARGS% -cp "%JAR%" -o "%NATIVE_WORKER_OUT%\peppol-utils-worker" com.facturxutils.desktop.worker.InvoiceWorkerMain
if errorlevel 1 goto :failed

copy /Y "%CACERTS%" "%NATIVE_WORKER_OUT%\cacerts" >nul || goto :failed

rem A missing job must end with exit code 2 (usage or request error) without opening anything.
"%NATIVE_WORKER_OUT%\peppol-utils-worker.exe" --job "%TEMP%\peppol-utils-no-such-job"
if not "%ERRORLEVEL%"=="2" (
  echo ERROR: The native worker did not exit with code 2 for a missing job.
  goto :failed
)

echo SUCCESS: native worker built in %NATIVE_WORKER_OUT%
if not defined NO_PAUSE pause
exit /b 0

:select_jdk
rem Maven must run on JDK 25 and never on GraalVM; the shared helper decides.
call "%ROOT%\tools\select-maven-jdk.cmd" ", or set NATIVE_WORKER_JAR to a built JAR"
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
echo FAILED: the native worker was not built.
if not defined NO_PAUSE pause
exit /b 1

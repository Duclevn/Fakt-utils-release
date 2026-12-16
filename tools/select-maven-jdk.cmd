@echo off
rem Shared by the native build and metadata scripts: pick the JDK that runs Maven.
rem
rem Maven must run on JDK 25 and never on GraalVM. Prefers JAVA25_HOME over JAVA_HOME,
rem refuses a GraalVM or a non-25 JDK, and puts the chosen JDK first on PATH. Call it with
rem "call", without setlocal, so JAVA_HOME and PATH stay set for the caller; the exit code
rem is 1 when no suitable JDK was found.
rem Optional argument: extra text for the "not set" message (what else the caller accepts).

set "MAVEN_JDK="
if defined JAVA25_HOME if exist "%JAVA25_HOME%\bin\java.exe" set "MAVEN_JDK=%JAVA25_HOME%"
if not defined MAVEN_JDK if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "MAVEN_JDK=%JAVA_HOME%"
if not defined MAVEN_JDK (
  echo ERROR: Set JAVA25_HOME or JAVA_HOME to a JDK 25 for Maven%~1.
  exit /b 1
)
if defined GRAALVM_HOME if /i "%MAVEN_JDK%"=="%GRAALVM_HOME%" (
  echo ERROR: Maven must not run on GraalVM ^(%MAVEN_JDK%^). Set JAVA25_HOME to a JDK 25.
  exit /b 1
)
if not exist "%MAVEN_JDK%\release" (
  echo ERROR: %MAVEN_JDK% has no release file; it is not a JDK 25 installation.
  exit /b 1
)
findstr /b /c:"IMPLEMENTOR=" "%MAVEN_JDK%\release" | findstr /i "GraalVM" >nul
if not errorlevel 1 (
  echo ERROR: Maven must not run on GraalVM ^(%MAVEN_JDK%^). Set JAVA25_HOME to a JDK 25.
  exit /b 1
)
findstr /b /r /c:"JAVA_VERSION=.25\." "%MAVEN_JDK%\release" >nul
if errorlevel 1 (
  echo ERROR: %MAVEN_JDK% is not a JDK 25 installation.
  exit /b 1
)
set "JAVA_HOME=%MAVEN_JDK%"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "MAVEN_JDK="
exit /b 0

@echo off
rem Shared by the native build and metadata scripts: sets PROJECT_VERSION from the root pom.xml
rem (the version of facturx-utils-parent), so a script builds the exact JAR name of this version
rem and never picks up a leftover JAR of another one. Call it with "call", without setlocal; the
rem exit code is 1 when the version could not be read.

set "PROJECT_VERSION="
for /f "usebackq delims=" %%V in (`powershell -NoProfile -ExecutionPolicy Bypass -Command "$m = [regex]::Match([IO.File]::ReadAllText('%~dp0..\pom.xml'), '<artifactId>facturx-utils-parent</artifactId>\s*<version>([^<]+)</version>'); if ($m.Success) { $m.Groups[1].Value }"`) do set "PROJECT_VERSION=%%V"
if not defined PROJECT_VERSION (
  echo ERROR: The project version could not be read from pom.xml.
  exit /b 1
)
exit /b 0

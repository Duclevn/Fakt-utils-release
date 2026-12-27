@echo off
setlocal
set "BASE_DIR=%~dp0"
set "MAVEN_VERSION=3.10.3"
set "MAVEN_HOME=%BASE_DIR%.mvn\apache-maven-%MAVEN_VERSION%"
set "MAVEN_ZIP=%BASE_DIR%.mvn\apache-maven-%MAVEN_VERSION%-bin.zip"
set "MAVEN_ZIP_TEMP=%MAVEN_ZIP%.download"
set "MAVEN_URL=https://archive.apache.org/dist/maven/maven-3/%MAVEN_VERSION%/binaries/apache-maven-%MAVEN_VERSION%-bin.zip"
set "MAVEN_SHA512=008350813d96c3c8acfb9aab794f4ee6604d6834a48b313201a4dbd37836b65b1a116dd1f70a6352155fd9cde0296574beb00ee74e9d3484ecd233932d298fe9"

if not exist "%MAVEN_HOME%\bin\mvn.cmd" (
  if not exist "%BASE_DIR%.mvn" mkdir "%BASE_DIR%.mvn"
  if not exist "%MAVEN_ZIP%" (
    powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -UseBasicParsing '%MAVEN_URL%' -OutFile '%MAVEN_ZIP_TEMP%'"
    if errorlevel 1 exit /b 1
    powershell -NoProfile -ExecutionPolicy Bypass -Command "$stream=[System.IO.File]::OpenRead('%MAVEN_ZIP_TEMP%'); try { $sha=[System.Security.Cryptography.SHA512]::Create(); try { $actual=([System.BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-','').ToLowerInvariant() } finally { $sha.Dispose() } } finally { $stream.Dispose() }; if ($actual -ne '%MAVEN_SHA512%') { Write-Error ('Maven archive SHA-512 mismatch: ' + $actual); exit 1 }"
    if errorlevel 1 (
      del /q "%MAVEN_ZIP_TEMP%" 2>nul
      exit /b 1
    )
    move /y "%MAVEN_ZIP_TEMP%" "%MAVEN_ZIP%" >nul
  )
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$stream=[System.IO.File]::OpenRead('%MAVEN_ZIP%'); try { $sha=[System.Security.Cryptography.SHA512]::Create(); try { $actual=([System.BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-','').ToLowerInvariant() } finally { $sha.Dispose() } } finally { $stream.Dispose() }; if ($actual -ne '%MAVEN_SHA512%') { Write-Error ('Cached Maven archive SHA-512 mismatch at %MAVEN_ZIP%: ' + $actual); exit 1 }"
  if errorlevel 1 exit /b 1
  rem Windows tar reads ZIP files; Expand-Archive fails when PowerShell 7 started this script.
  "%SystemRoot%\System32\tar.exe" -xf "%MAVEN_ZIP%" -C "%BASE_DIR%.mvn"
  if errorlevel 1 exit /b 1
)

call "%MAVEN_HOME%\bin\mvn.cmd" %*

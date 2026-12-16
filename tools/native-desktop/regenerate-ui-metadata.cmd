@echo off
setlocal EnableExtensions DisableDelayedExpansion

rem Regenerate facturx-desktop\native-desktop\metadata\generated, the reflection and resource
rem metadata of the JavaFX window, by running the JVM desktop under the GraalVM tracing agent
rem through the main UI flows (tools\native-desktop\ui-flows.ps1), then filtering the agent output
rem with tools\NativeMetadataTool.java (Rhino's bytecode compiler stays out, JAXB model classes are
rem widened, the veraPDF model is registered, native library resources are dropped).
rem Run it after any change to the UI, JavaFX or a dependency the window reaches, review the diff,
rem rebuild with build-native-desktop.cmd and run the smoke. The worker's own metadata is separate
rem (tools\native-worker\regenerate-metadata.cmd); the desktop image uses both.
rem
rem It drives the screen with UI Automation: run it on an interactive Windows desktop and do not
rem touch the mouse or keyboard until it ends (about three minutes).
rem
rem Environment:
rem   GRAALVM_HOME             GraalVM JDK 25 (its java provides the tracing agent)
rem   JAVA_HOME / JAVA25_HOME  JDK 25 for the Maven build
rem   NO_PAUSE                 skip the final pause

cd /d "%~dp0\..\.." || exit /b 1
set "ROOT=%CD%"
set "WORK=%ROOT%\facturx-desktop\target\native-desktop-trace"
set "TARGET=%ROOT%\facturx-desktop\native-desktop\metadata\generated"

set "GRAAL="
if defined GRAALVM_HOME if exist "%GRAALVM_HOME%\bin\java.exe" set "GRAAL=%GRAALVM_HOME%"
if not defined GRAAL if defined JAVA_HOME if exist "%JAVA_HOME%\bin\native-image.cmd" set "GRAAL=%JAVA_HOME%"
if not defined GRAAL (
  echo ERROR: GraalVM JDK 25 was not found. Set GRAALVM_HOME to its directory.
  goto :failed
)
rem Maven runs on JDK 25, never on the GraalVM above.
call "%ROOT%\tools\select-maven-jdk.cmd"
if errorlevel 1 goto :failed

echo Building the shaded JAR and the test classes...
call "%ROOT%\mvnw.cmd" -q -pl facturx-desktop -am -DskipTests package
if errorlevel 1 goto :failed
rem The exact JAR of this project version: a leftover JAR of another version is never picked.
call "%ROOT%\tools\project-version.cmd"
if errorlevel 1 goto :failed
set "JAR="
if exist "%ROOT%\facturx-desktop\target\fakt-utils-%PROJECT_VERSION%.jar" set "JAR=%ROOT%\facturx-desktop\target\fakt-utils-%PROJECT_VERSION%.jar"
if not defined JAR (
  echo ERROR: The shaded desktop JAR was not found.
  goto :failed
)

if exist "%WORK%" rmdir /s /q "%WORK%"
mkdir "%WORK%\agent" || goto :failed

rem A native image cannot define classes at run time, so veraPDF's Rhino must use its interpreter;
rem tracing a JAR without the compiler makes the agent record only the interpreter's code paths.
set "INTERPRETER_JAR=%WORK%\peppol-utils-interpreter.jar"
"%GRAAL%\bin\java.exe" -cp "%JAR%" "%ROOT%\tools\NativeMetadataTool.java" interpreter-jar "%JAR%" "%INTERPRETER_JAR%"
if errorlevel 1 goto :failed

powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%\tools\native-desktop\stage-javafx.ps1" -Jar "%JAR%" -OutDirectory "%WORK%\javafx" -Pom "%ROOT%\pom.xml"
if errorlevel 1 goto :failed

echo Writing the synthetic fixtures...
"%GRAAL%\bin\java.exe" -cp "%ROOT%\facturx-desktop\target\test-classes;%INTERPRETER_JAR%" "%ROOT%\tools\native-desktop\MakeFixtures.java" "%WORK%\fixtures"
if errorlevel 1 goto :failed

rem Each path is quoted: the line becomes the command line of java.exe, and a project folder may hold spaces.
> "%WORK%\java-arguments.txt" echo "-agentlib:native-image-agent=config-merge-dir=%WORK%\agent" --enable-native-access=ALL-UNNAMED "-Djava.library.path=%WORK%\javafx" -cp "%INTERPRETER_JAR%" com.facturxutils.desktop.NativeDesktopMain
rem The traced JVM run keeps its standard error in a file and is not checked for exceptions.
set "UI_FLOWS_STDERR=%WORK%\trace-stderr.txt"
echo Tracing the desktop flows ^(do not touch the mouse or keyboard^)...
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%\tools\native-desktop\ui-flows.ps1" -ExePath "%GRAAL%\bin\java.exe" -ExeArgumentsFile "%WORK%\java-arguments.txt" -Fixtures "%WORK%\fixtures" -SampleUbl "%ROOT%\facturx-desktop\src\test\resources\samples\france-ctc-regression-anonymized-ubl.xml" -WorkRoot "%WORK%" -Tag trace -Graceful
if errorlevel 1 (
  echo ERROR: A UI flow failed; the trace would be incomplete.
  goto :failed
)

"%GRAAL%\bin\java.exe" -cp "%INTERPRETER_JAR%" "%ROOT%\tools\NativeMetadataTool.java" filter "%WORK%\agent" "%TARGET%"
if errorlevel 1 goto :failed

echo SUCCESS: review and commit %TARGET%
if not defined NO_PAUSE pause
exit /b 0

:failed
echo FAILED: the native desktop metadata was not regenerated.
if not defined NO_PAUSE pause
exit /b 1

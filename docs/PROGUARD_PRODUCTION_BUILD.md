# ProGuard distribution builds

Maven Shade makes runnable JARs. The optional `proguard` profile then creates an additional JAR by removing unreachable code. It preserves original class and member names, source filenames (`SourceFile`) and line numbers (`LineNumberTable`). Optimization and obfuscation are disabled. You can read a stack trace without a mapping file.

The Maven classifier `obfuscated` and the smoke script name `protected-artifact-smoke.ps1` are retained for compatibility with existing scripts. Public download names have no classifier.

## Requirements

Use the Maven Wrapper with `JAVA_HOME` set to JDK 25.0.5.1 or a newer JDK 25 with `jmods`. Maven uses that JDK for all modules. Core and CLI target Java 21. The JavaFX desktop targets Java 25. Both ProGuard profiles pair ProGuard 7.10.0 with `proguard-core` 9.4.1, overriding the older core in `proguard-maven-plugin` 2.7.0.

## Local commands

Run from the repository root. Start with a clean test run. For the ordinary shaded JAR, omit `-Pproguard`.

```powershell
.\mvnw.cmd clean test
.\mvnw.cmd -pl facturx-cli -am package -Pproguard
java -jar facturx-cli\target\fakt-utils-cli-2.5.5-obfuscated.jar --help
.\mvnw.cmd -pl facturx-desktop -am package -Pproguard
java -jar facturx-desktop\target\fakt-utils-2.5.5-obfuscated.jar
```

Build the universal desktop JAR and run the smoke checks before cleaning Maven output.

```powershell
.\mvnw.cmd -pl facturx-desktop -am package -Puniversal,proguard
powershell -ExecutionPolicy Bypass -File tools\protected-artifact-smoke.ps1 -JarPath facturx-desktop\target\fakt-utils-2.5.5-universal-obfuscated.jar
```

On Windows, `.\build-desktop-proguard.cmd` automates the universal build, moves the JAR to `build\fakt-utils-2.5.5.jar`, writes SHA-256 and local `.build.json` sidecars, archives seeds, runs the smoke checks and cleans Maven output. It resolves the version from Maven. Set `REQUIRE_CLEAN_RELEASE=1` to reject a dirty checkout. The [Windows installer](../installer/windows/README.md) builds the native image from the default shaded desktop JAR.

## What shrinking retains

- `proguard-common.pro` keeps the CLI, JavaFX and worker entry points, the public `com.facturxutils.core` API, enums, runtime annotations and models used through reflection. JavaFX, Jackson, JAXB, Helger/phive, Saxon, veraPDF, Bouncy Castle, DNS and invoice syntax libraries rely on runtime discovery.
- Shade merges service descriptors. The desktop build restores the two Java 18 dnsjava resolver classes at the JAR root after ProGuard processes the multi-release input.
- `proguard-release.pro` includes compatibility suppressions for optional integrations in `proguard-suppressions.pro`. To investigate missing references, use the diagnostic profile below. It omits those suppressions and can fail on optional classes. Review each warning before changing a keep rule or suppression.

```powershell
.\mvnw.cmd -pl facturx-desktop -am package -Puniversal,proguard -Dproguard.diagnostics=true
```

## Private diagnostics

The plugin requests seed and mapping reports under each module’s `target` directory. Neither report is attached as a Maven artifact. With `-dontobfuscate` the wrapper does not read or require a mapping. It archives the seeds, which list items matched by keep rules, and `proguard-diagnostics.json` under the JAR’s SHA-256. No usage report is requested.

The default archive root is `%LOCALAPPDATA%\Peppol-utils\proguard-diagnostics`. Set `PROGUARD_DIAGNOSTICS_DIR` to a real directory outside the repository to override it. The wrapper checks the destination before cleaning, verifies existing archives before reuse and preserves Maven output if archiving fails. Keep diagnostics and build JSON out of Git, workflow uploads and release assets.

## Release checks

[GitHub Actions](../.github/workflows/release.yml) builds the shrunk universal JAR from the public tag and also builds and checks the standard shaded CLI, the native desktop and the Windows installer. The draft contains only the universal JAR and its SHA-256 sidecar. [Verify each download](../README.md#verify-a-download) before publication.

- Keep the universal JAR below 80,000,000 bytes. The smoke script checks the size, readable application classes, legal files, four JavaFX native platforms, synthetic invoice operations and desktop startup.
- Check the CLI with `--help` and offline JSON commands. `tools/cli-package-smoke.ps1` accepts the universal JAR and the CLI JAR, and `build-desktop-proguard.cmd` runs it on the final JAR. After dependency or keep-rule changes, check XML and PDF validation, both conversion directions, visualization, service discovery and the supported desktop platforms.

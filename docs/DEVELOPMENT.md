# Developing Fakt-utils

[Requirements](#requirements) | [Desktop application](#desktop-application) | [CLI](#cli) | [Tests and CI](#tests-and-ci) | [Feature history](FEATURE_HISTORY.md) | [Full user guide](guide/README.md)

## Privacy and save behavior

Invoice opening, editing, validation, conversion, visualization, and saving are local. Network access occurs only when a user explicitly starts a Peppol lookup, a Peppol Directory search or `About` > `Check for updates`. A lookup sends the participant ID; a Directory search sends the typed text and its filters (country, Billing invoice) to directory.peppol.eu and test-directory.peppol.eu; a check for updates sends one request without parameters to github.com. Nothing else from the open invoice is sent.

Saving can overwrite the opened invoice and does not create a backup. PDF changes are staged, the edited XML is validated, and Mustangproject's `ZUGFeRDExporterFromA3` re-embeds the XML. The staged PDF is then checked by Kaltblut BR-HYBRID/XMP and veraPDF PDF/A-3 validation before replacement; malformed or unreadable embedded XML, missing attachments, and PDF/container safety findings remain blocking. If the user chooses `Save anyway`, XML schema/profile/business-rule findings may remain, but the hybrid container and PDF/A checks still have to pass. Before the sanitized Mustang retry, PDFBox may remove only the Factur-X attachment references, an empty AcroForm with no widget annotations, and unembedded Standard-14 Helvetica/Times-family fonts; it preserves unrelated name trees and associated files. A supported font substitution retains widths and an existing ToUnicode map where possible, but may normalize a non-PDF/A source encoding to WinAnsi; final validation remains authoritative for PDF/A-3U Unicode requirements. Non-empty forms, widgets, signature fields, arbitrary fonts, and fonts that cannot be mapped remain untouched and are still enforced by final validation. The standalone XML `ALLOW_INVALID_XML` API retains its explicit low-level behavior for writing invalid XML. The desktop shows the complete validation details in a resizable, scrollable dialog. The validation drawer's `⋯` menu also offers `Repair PDF container`, an explicit repair that preserves the embedded XML and creates a validated repaired copy without overwriting the original. Make a copy before editing production or customer invoices.

## Requirements

- JDK 25.0.5.1 or newer within 25 to build, test, package, and run the application. The core and CLI modules still compile for Java 21; the desktop compiles for Java 25 because JavaFX 27 requires Java 25. Do not switch to another JDK until a ProGuard build with it is verified.
- The Maven wrapper included in this repository.
- Only for the native desktop, the native worker, and the Windows installer: GraalVM Community 25.0.5.0.3 (`GRAALVM_HOME`) and, on Windows, the Visual Studio C++ build tools with the Windows SDK.

On macOS and Linux, replace `.\mvnw.cmd` with `./mvnw` in the commands below. On Windows, run the PowerShell scripts under `tools\` as `powershell -ExecutionPolicy Bypass -File <script>`, as shown below: the default execution policy of Windows refuses `.\script.ps1`.

## Desktop application

Build the platform-specific runnable JAR:

```powershell
.\mvnw.cmd -pl facturx-desktop -am package
java -jar facturx-desktop\target\fakt-utils-2.5.5.jar
```

The shaded JAR contains the application and its runtime libraries. JavaFX native files are platform-specific, so distribute it to users on the same operating-system/CPU family used for the build.

Build a universal JAR for Windows x64, Linux x64/ARM64, and macOS on Apple Silicon:

```powershell
.\mvnw.cmd -pl facturx-desktop -am package -Puniversal
java -jar facturx-desktop\target\fakt-utils-2.5.5-universal.jar
```

Run the desktop directly from source during development:

```powershell
.\mvnw.cmd -pl facturx-desktop -am compile exec:java
```

Build the ProGuard universal release artifact with JDK 25:

```powershell
$env:NO_PAUSE = "1"
.\build-desktop-proguard.cmd
```

The script performs a clean universal build, resolves the project version from Maven, moves the final release JAR into `build\fakt-utils-<version>.jar`, creates verified `.sha256` and `.build.json` sidecars, and cleans Maven output again. The resulting JAR supports Windows x64, Linux x64/ARM64, and macOS on Apple Silicon. ProGuard removes unused code and keeps readable names and line numbers. Before cleanup, the wrapper archives the ProGuard seed file in the per-user `%LOCALAPPDATA%\Peppol-utils\proguard-diagnostics` directory by default. Set `PROGUARD_DIAGNOSTICS_DIR` to override that private location; it must be outside the repository. See [PROGUARD_PRODUCTION_BUILD.md](PROGUARD_PRODUCTION_BUILD.md) for the shrinking rules and build variants.

### Native desktop (Windows installer)

The Windows installer ships one GraalVM native-image executable, `Fakt-utils.exe`, that is both the JavaFX window and the invoice worker: `NativeDesktopMain` runs the worker for `--job <dir>` and opens the window otherwise. There is no private Java runtime, JAR or separate worker in the installer, and no JVM fallback: if the executable cannot start itself, the desktop says so and points to reinstalling or to the universal JAR. The folder also holds the `javafx\` DLLs (their version must equal the JavaFX version of the build, which the script checks), the JDK shim DLLs, and `cacerts`. Build it from the original shaded JAR:

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-desktop.cmd   # -> facturx-desktop\target\native-desktop\Fakt-utils.exe
```

`NATIVE_DESKTOP_OUT` (and `NATIVE_WORKER_OUT` for the worker) may name another output folder; the script deletes it before a build only when it is the default folder, empty, or holds an earlier build. See [facturx-desktop/native-desktop/README.md](../facturx-desktop/native-desktop/README.md) for the layout, the window's reachability metadata and `tools\native-desktop\regenerate-ui-metadata.cmd`, and the UI flow script that smoke-tests the executable. GluonFX is not used because it does not support JavaFX 25 or 27.

### Native worker

The desktop runs validation, conversion, visualization, PDF inspection, and Peppol lookups in a one-shot worker process. The universal JAR starts that worker on a JVM. A GraalVM native-image build of the same worker entry point needs a fraction of the JVM worker's start-up time and memory and returns identical results; the Windows installer gets it as part of the native desktop above, and the standalone build serves the worker-only tests, CI, and Linux/macOS. Build it for the current OS and CPU:

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-worker.cmd     # -> facturx-desktop\target\native-worker\
```

On Linux and macOS, run `./build-native-worker.sh`. The [native worker workflow](../.github/workflows/native-worker.yml) builds and tests the worker on Windows for every push and pull request. A manual run adds Linux, and macOS when selected. Linux stays manual until its reachability metadata is regenerated: the current Linux worker fails part of the equivalence test. To regenerate metadata on Linux or macOS, run `./tools/native-worker/regenerate-metadata.sh` manually.

The worker is compiled from the original shaded JAR, never from the ProGuard output, and does not change the universal JAR. See [facturx-desktop/native-worker/README.md](../facturx-desktop/native-worker/README.md) for the reachability metadata, its regeneration, and the JVM-versus-native equivalence test.

Java archives use the repository's fixed Maven output timestamp so repeated
builds from the same source revision are reproducible. Verify this locally with
`powershell -ExecutionPolicy Bypass -File tools\verify-reproducible-jars.ps1`; the check performs two
clean JDK 25 reactor packages and compares SHA-256 hashes for every produced
Maven JAR.

For optional local PDF regression tests, see [Tests and CI](#tests-and-ci).

## CLI

The desktop JAR runs the same commands: `FacturxDesktopLauncher.isCommand` hands every first argument that is not a `.pdf` or `.xml` file to `FacturxCli`, in the same JVM and without JavaFX. The native Windows executable has no console and does not offer them.

Build and smoke-test the separate CLI JAR, which also runs on Java 21:

```powershell
.\mvnw.cmd -pl facturx-cli -am package
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar --help
```

Commands write JSON results to standard output and JSON errors to standard error; a missing or extra argument is refused the same way, with exit code 2. `--help`
prints the human-readable command reference and `--version` the CLI version; every operational failure returns a nonzero
exit code (2 for a usage error, such as an unknown option, an unregistered `--rule-set-version`, a file that is not `.pdf` or `.xml`, or an `extract` target that is the input PDF; an unexpected `Error` also prints a JSON error and exits with 2). On Windows, Java receives arguments through the ANSI code page, which replaces letters it lacks (`đơn` can
arrive as `don` or `?`); the CLI finds such a path again and refuses, with an `Ambiguous path` error, an argument that can
name more than one existing file.

```powershell
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar inspect invoice.pdf
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar extract invoice.pdf factur-x.xml
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar validate invoice.xml
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar validate invoice.xml --rule-set-version <a version from "ruleSet.versions">
java -jar facturx-cli\target\fakt-utils-cli-2.5.5.jar save invoice.pdf edited.xml
```

## Project structure

- `facturx-core`: invoice parsing, summarization, validation, conversion, Peppol discovery, and safe-save APIs.
- `facturx-desktop`: the programmatic JavaFX desktop app and shaded desktop distribution.
- `facturx-cli`: the command line. Its own small JAR (`facturx-cli-<version>.jar`) goes into the desktop JAR; Shade writes the runnable CLI beside it as `fakt-utils-cli-<version>.jar`.
- `facturx-desktop/src/main/resources/com/facturxutils/desktop/en16931-bt-paths.json`: the EN 16931 business terms (BT-n) with their English names, their CII and UBL element paths and the child order of the elements on those paths, used for the XML editor's ghost line for a missing element. It is generated at development time by `tools/bt-paths/generate_bt_paths.py` from the three-way EN 16931 field mapping `docs/en16931-2017-syntax.md` of `phax/en16931-cii2ubl` (Apache License 2.0; the commit is recorded in the file) and from the CII D16B and UBL 2.1 XSDs in the `ph-cii-d16b` and `ph-ubl21` jars, which give the child order and against which every path is checked. The mapping's abbreviated names are written out, and the terms that depend on a qualifier (a type code, the charge indicator, an attribute) are left out. Nothing is parsed from an XSD at run time.
- `docs/VALIDATION_ARCHITECTURE.md`: current validator routing and finding model.
- `LICENSE`, `NOTICE` and `legal/THIRD-PARTY-NOTICES.txt` ship with both JARs and Windows packages. See [packaging and notice generation](../installer/windows/README.md#license-files).

## Validation model

Default validation securely parses the XML, detects its syntax/profile and VESID, and runs the registered phive rule set. For hybrid PDFs, XMP metadata and the embedded invoice filename preserve the Factur-X/ZUGFeRD container identity even when BT-24 is the generic EN 16931 identifier, so the matching profile rules are selected. Kaltblut validates the complete hybrid container, including BR-HYBRID rules and veraPDF PDF/A conformance; its extractor is used first, with the existing PDFBox reader retained as a compatibility fallback.

The default (`Auto` in the desktop) and `France CTC` profiles route France PPF Flux 1 and Flux 10 directly through the Helger phive rule sets. Flux 1 CII/UBL documents select the highest registered `fr.ctc.flux1:cii-demarrage` version (currently 1.2), `cii-cible`, `ubl-invoice-demarrage/cible`, or `ubl-creditnote-demarrage/cible` from the BT-24/CustomizationID trajectory; the namespace-less Flux 10 `<Report>` format selects the highest registered `fr.ctc.flux10:report` version (currently 1.2). With `France CTC` chosen, other supported CII, UBL Invoice/CreditNote, Factur-X, and CDAR documents run the detected compliance/profile VESID plus the latest matching `fr.ctc` VESID (currently 1.4-04); an older France CTC release that the build packages (1.3.1) can be chosen under `Rule set`. Factur-X BASIC WL, EN 16931, and EXTENDED use the dedicated `fr.ctc:facturx-*` sets when registered; those start with 1.4-04, so an older release chosen for a Factur-X PDF adds the French rules of that release's CII set (EXTENDED-CTC-FR CII for EXTENDED) to today's Factur-X rules. Results inherited from EN 16931 stay in the first layer, while only `BR-FR-Flux2`/`BR-FR-CDV` artefacts appear in the France CTC layers. The desktop labels the France CTC findings `FR CTC`.

All routes preserve severity, validation layer, rule code, message, location, failed test, source, artifact, and validator flag/role when supplied. See [docs/VALIDATION_ARCHITECTURE.md](VALIDATION_ARCHITECTURE.md) for details.

## Tests and CI

Run the complete reactor tests:

```powershell
.\mvnw.cmd clean test
```

Run core tests or a focused class:

```powershell
.\mvnw.cmd -pl facturx-core test
.\mvnw.cmd -pl facturx-core -Dtest=FacturxServiceTest test
```

The repository omits all three optional Factur-X PDF samples. `FacturxServiceTest`
skips tests whose sample is missing. To run them locally, put each PDF in the
ignored `facturx-core/local-test-fixtures/` directory under the name below or
pass its path to Maven. Keep these PDFs out of Git and public CI.

| Sample file | Maven property for another location |
| --- | --- |
| `official-en16931-sample.pdf` | `-Dfacturx.sample.pdf=<path>` |
| `official-extended-sample.pdf` | `-Dfacturx.extended.sample.pdf=<path>` |
| `french-pilot-sample.pdf` | `-Dfacturx.french-pilot.sample.pdf=<path>` |

Compare a built native worker, or the native desktop executable, with the JVM worker on about 175 scenarios (the client
tests then also run on the native worker):

```powershell
.\mvnw.cmd -pl facturx-desktop -am test "-Dtest=NativeWorker*Test,InvoiceWorkerClientTest" -Dsurefire.failIfNoSpecifiedTests=false `
  "-Dpeppolutils.worker.nativeExecutable=$PWD\facturx-desktop\target\native-desktop\Fakt-utils.exe"
```

Use `...\target\native-worker\peppol-utils-worker.exe` for the standalone worker.

To exercise a packaged JAR on macOS or Linux, run `tools/desktop-check/run.sh <jar> <new folder>`. It drives the current display and adds a temporary printer. On Linux, run it under `xvfb-run` with a window manager to keep your own screen free.

GitHub Actions runs Java 25 tests on Windows and Linux, performs Windows CLI,
desktop, protected-artifact, and embedded-adapter smoke checks, builds the
native worker and runs its equivalence test on Windows (Linux and macOS on
manual dispatch), and runs the
scheduled dependency-review workflow. The dependency workflow publishes a
pinned-plugin dependency tree, CycloneDX SBOM, license inventory, and osv.dev
vulnerability report; it is a visibility/review control and does not claim
that a particular CVE is present or absent. For a public release the tagged workflow builds and checks the JARs, the native desktop and the installer, then attests and drafts only the universal JAR; Windows users install from Microsoft Store or winget.

## Main libraries

- Kaltblut with veraPDF for Factur-X/ZUGFeRD hybrid PDF extraction and validation.
- Mustangproject for Factur-X re-embedding (`ZUGFeRDExporterFromA3`). Its own visualizer is not used, and Apache FOP, Batik and its visualizer stylesheets and fonts other than Source Sans Pro are left out of the build.
- phlox for `Visualize from XML`: it reads the UBL or CII XML into its EN 16931 model (the app's own readers do this for [national formats](VALIDATION_ARCHITECTURE.md#national-formats)) and draws the PDF with the app's own compact layout (`visualization-template.ptpl`), the app's colours (`visualization-theme.json`) and Source Sans Pro. The template replaces phlox's default layout, so a phlox upgrade does not bring layout changes; `XmlVisualizationTemplateTest` loads it with phlox's coverage mode `REJECT`, so a business term it does not show (including one a new phlox version adds) fails the build. The XML is parsed by the hardened parser and read without XSD validation, so an invoice that is still being edited renders; anything but an EN 16931:2026 BT-24 is read as the 2017 syntax. phlox's "Generated by phlox" page stamp is switched off, and About credits phlox instead. The words of the template are in `visualization-labels*.properties`, one file per language of the desktop with the same keys, and `VisualizationLabels` also translates the codes that phlox knows in English only. `new FacturxService(Locale)` chooses the language of the pages. The footer names the program in `Visualize from XML` only: in the pages of a hybrid PDF, `app.made.with` is empty. Characters outside the Latin, Greek and Cyrillic scripts (Japanese or Arabic, for example) show as `?`.
- Apache PDFBox for PDF attachment fallback handling and JavaFX page rendering.
- phax DDD and phive rules for syntax/profile detection and standards validation, including `phive-rules-france` for France CTC Flux 2/CDAR rules, the Dutch, Romanian, Croatian, Serbian and Peppol PINT (United Arab Emirates) modules and `phive-rules-ebinterface` (Austria), `phive-rules-fatturapa` (Italy) and `phive-rules-ksef` (Poland) for [national rule sets](VALIDATION_ARCHITECTURE.md#national-rule-sets).
- Saxon HE and ph-schematron remain transitive compatibility dependencies where required by the Helger graph; Flux 1 routing itself uses the dependency-supplied phive VESIDs above.
- `en16931-cii2ubl` for CII-to-UBL conversion.
- `en16931-ubl2cii` for UBL Invoice/CreditNote-to-CII conversion.
- `peppol-smp-client` for Peppol SML/SMP discovery.
- ph-redact 2.0.0 (Apache-2.0) for `Tools` > `Save anonymized copy`: only its two XSLT 1.0 stylesheets are used (the Maven dependency excludes all its transitive dependencies), imported by the app's `anonymize-cii.xslt`/`anonymize-ubl.xslt` (which keep the VAT country prefix) and run on Saxon. `XmlAnonymizationSupport` parses with the hardened parser first and refuses a result that still holds an original identity value.
- The OpenPeppol eDEC Code Lists v9.8 (`docs.peppol.eu/edelivery/codelists`), bundled as JSON under `com/facturxutils/desktop/codelists/` for `Tools` > `Peppol code lists`; `CodeListCatalog` reads them offline and checks their version.
- JavaFX and RichTextFX for the desktop interface and XML editor.

## Desktop messages

Add a descriptive key to messages.properties beside the desktop CSS and supply the same key in _fr, _de, _es and _nl. Use Messages.text with MessageFormat arguments and choice patterns for counts. Keep complete sentences in each bundle. Use @shortcut@, @shift@, @enter@ and @esc@ for inline key names. Messages.shortcut formats them before arguments are inserted. Keep data and worker output locale independent, except the invoice pages: the request names their language (`WorkerRequest.withLanguage`). Use -Dpeppolutils.language=de to override the saved preference. Surefire defaults to English. The UI automation script passes PEPPOLUTILS_UI_FLOW_LANGUAGE=en to the launched process because the native executable treats command-line options as application arguments. The system property takes precedence.

### Desktop worker errors

The JVM and native workers send `CORE_<FacturxException.Code>` with the original English diagnostic for coded core failures. Deploy matching clients and workers. WorkerResultAdapter restores the exception so the desktop can translate by code. A failed inspection after a successful save keeps the written XML and validation report and displays a reload warning.

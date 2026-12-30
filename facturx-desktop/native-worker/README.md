# Native invoice worker

The desktop runs every heavy operation (XML and PDF validation, conversion,
visualization, Peppol lookups) in a one-shot worker process
(`com.facturxutils.desktop.worker.InvoiceWorkerMain`, command line exactly `--job <dir>`; the desktop
passes `.` and starts the worker with the job directory as its working directory, because a path in
the command line would lose characters the Windows ANSI code page lacks, such as Vietnamese letters
in a profile name). The
universal JAR starts that worker on a JVM. The Windows installer instead ships a GraalVM
native-image build of the same entry point, which starts in a fraction of the time and needs less
memory. Both workers run the same code and must return the same results.

## Layout

| Path | Purpose |
| --- | --- |
| `native-image.args` | Flags shared by every platform. |
| `metadata/generated/reachability-metadata.json` | Reflection, JNI and resource metadata recorded by the tracing agent and filtered by `tools/NativeMetadataTool.java`. Contains class and resource names only. |
| `metadata/manual/reachability-metadata.json` | Entries the agent cannot record, with the reason below. |
| `../../build-native-worker.cmd` / `.sh` | Build the worker for the current OS and CPU. |
| `../../tools/native-worker/regenerate-metadata.cmd` / `.sh` | Regenerate `metadata/generated`. |

Manual entries:

- `sun.net.dns.ResolverConfigurationImpl` fields `os_searchlist` and `os_nameservers` are read from
  native code. The class is initialized at run time (`native-image.args`); build-time
  initialization would cache the build JVM's JNI field ids, leave dnsjava without name servers,
  and break SMP lookups on Windows.
- `jakarta.xml.ws.WebServiceFeature`: the SMP JAXB model introspects the W3C endpoint reference
  methods, which name this type.
- `java.lang.Long` and `java.lang.Number` are serializable. They were added for the Java-serialized font cache of Apache FOP, which the former Mustang visualizer read. FOP is no longer bundled (`Visualize from XML` uses phlox), so nothing in the application needs them any more; they stay until the manual metadata is next trimmed together with a native rebuild and an equivalence run.
- UBL 2.1 credit notes have their own JAXB package (`creditnote_21`). Its `ObjectFactory`,
  `CreditNoteType`, `jaxb.index`, schema and stylesheet were never loaded by an invoice-only trace,
  so converting a credit note failed on the native worker only. The scenario set now includes
  credit notes (validate, convert both ways, visualize) and a party name with such characters.
- The date and time JAXB adapters of `com.helger.jaxb.adapter` (`AdapterXMLOffsetDateTime` and the
  ten others), with their no-argument constructors: JAXB creates an adapter by reflection only when
  a document carries a field of its type. The traced SMPs never published a `ServiceActivationDate`,
  so a participant whose endpoint has one (for example an SMP of Generix) failed every endpoint
  metadata read on the native worker only, and the lookup said the Billing metadata could not be
  verified. `NativeWorkerMetadataTest` checks that every adapter of the package is registered.
- The code names of `en16931-basics` in French, Spanish and Dutch (`properties/<language>`, read as
  resource bundles). Without them the invoice pages name codes such as the VAT category in English.
- Resource globs for data the libraries pick by document content: phive Schematron XSLT and XSD
  (`external/**`, `schemas/**`, ...), Saxon, PDFBox/FontBox and veraPDF profile resources. The agent records only the files the traced scenarios opened, so an invoice
  of another profile or syntax would otherwise miss its rules. The W3C DTD catalog of
  `org/xmlresolver` is left out: the hardened parser never loads DTDs.

`native-image.args` also sets `-H:+AddAllCharsets`, so that any encoding an XML declaration names
decodes as it does on the JVM, and `-H:IncludeLocales=en-GB,fr,de,es,nl`, the languages of the
invoice pages: a native image otherwise carries only the build machine's default locale, and the
rendered dates, amounts and country names would differ from the JVM worker's.

The filter in `tools/NativeMetadataTool.java` widens two families the agent records only partly:

- JAXB model classes (a package with an `ObjectFactory`) keep all declared fields and
  constructors, because JAXB reflects only on the elements a document contains.
- Every veraPDF model class (`org.verapdf.model`, `org.verapdf.gf.model`) keeps its public
  methods, because the PDF/A rule scripts call the getters a profile names by reflection.

## Building

Requirements: GraalVM JDK 25 (`GRAALVM_HOME`), JDK 25 for Maven (`JAVA_HOME` or `JAVA25_HOME`),
and on Windows the MSVC build tools (Visual Studio Build Tools with the C++ workload; the script
finds `vcvars64.bat` through `vswhere`, or take it from `VCVARS64`). A build peaks near 11 GB of
memory and takes about a minute.

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-worker.cmd          # -> facturx-desktop\target\native-worker\
```

```bash
GRAALVM_HOME=/path/to/graalvm ./build-native-worker.sh   # -> facturx-desktop/target/native-worker/
```

The image uses the default `-O2` optimization level and the Serial GC with a 32 MB young
generation. On the Windows reference machine `-Os` made the executable 15% smaller (207 instead of
243 MB) but every operation 10-45% slower for about 4% less memory, so it is not used.

The worker uses the default shaded desktop JAR before ProGuard shrinking. The native image build uses its own reachability metadata.

The output folder holds `peppol-utils-worker` (`.exe` on Windows), the JDK libraries the image
loads next to it, and `cacerts`. The worker uses `cacerts` as `javax.net.ssl.trustStore` (a native
image has no `java.home`), copied from JDK 25, so TLS trust matches the JVM worker. The Windows installer does not ship this
standalone worker: the native desktop (`../native-desktop/README.md`) is the same worker entry point
inside `Fakt-utils.exe`, and its build uses this folder's metadata too. This build serves the
worker-only tests, the CI workflow, and Linux/macOS.

## Testing against the JVM worker

`NativeWorkerEquivalenceTest` runs well over 100 synthetic scenarios (it fails below 100) (both syntaxes, both
validation profiles, Flux 1 Base and Full in both syntaxes, Flux 1 and Flux 10
detection, Factur-X, signed, encrypted, truncated and oversized PDFs, malformed and hostile XML)
through the JVM worker and the native worker and requires identical results. It compares the
status, error code and message, every finding with its source location, failed test, role and
guidance, and every output with its name, kind and report
(`NativeWorkerFingerprintTest` checks that each of these fields counts). PDF outputs are compared
by page count and extracted text, because they carry a creation date; Peppol results by their
decoded fields without the lookup time; and the per-job directory name is masked. It is
skipped unless `peppolutils.worker.nativeExecutable` names a built worker. With that property set,
`InvoiceWorkerClientTest` also runs its client tests on the native worker:

```powershell
.\mvnw.cmd -pl facturx-desktop -am test "-Dtest=NativeWorker*Test,InvoiceWorkerClientTest" `
  "-Dpeppolutils.worker.nativeExecutable=$PWD\facturx-desktop\target\native-worker\peppol-utils-worker.exe" `
  "-Dpeppolutils.native.network=true" -Dsurefire.failIfNoSpecifiedTests=false
```

`peppolutils.native.network=true` adds two lookups against the Peppol TEST network
(`0208:0000000097`, not registered, and the public test participant `9915:test`) and
`peppolutils.native.fixtures=<dir>` adds local official PDFs (validated, converted both ways and
visualized), which are never committed.

## Regenerating the metadata

Run `tools/native-worker/regenerate-metadata.cmd` (or `.sh`) after a dependency upgrade or a change
to code the worker reaches. It builds the JAR, removes Rhino's bytecode compiler from a copy (a
native image cannot define classes at run time, so veraPDF's Rhino must use its interpreter, and the
agent must record the interpreter paths), runs the scenario list under the tracing agent, and filters
the result. The trace needs the network: it runs the Peppol TEST lookups and a Directory search by
default, because metadata traced offline lacks those paths and the native lookup then fails.
`REGENERATE_NETWORK=0` traces offline for a quick local check only. Review the diff, rebuild, and run the equivalence test. To find gaps, build once with
`NATIVE_WORKER_EXTRA_ARGS=--exact-reachability-metadata -R:MissingRegistrationReportingMode=Warn
-H:+ParseRuntimeOptions` and read the warnings the equivalence test provokes on stderr.

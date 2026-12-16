# Native desktop (Windows)

The Windows installer ships one GraalVM native-image executable, `Fakt-utils.exe`, that is both the
JavaFX window and the invoice worker. Its entry point is
`com.facturxutils.desktop.NativeDesktopMain`: with `--job <dir>` as first argument it runs
`InvoiceWorkerMain` (the same one-shot worker as the JVM and the former separate native worker),
otherwise it opens the window. The desktop starts a copy of the same executable as its worker, so there
is no JVM worker and no JVM fallback in this build; if the executable cannot start itself, the user gets
a message that points to reinstalling or to the universal JAR. The universal JAR keeps the JVM worker
and is unchanged.

## Layout

| Path | Purpose |
| --- | --- |
| `native-image.args` | Flags that only the desktop image adds to `../native-worker/native-image.args` (none at present). |
| `metadata/generated/reachability-metadata.json` | Reflection, JNI and resource metadata of the window, recorded by the tracing agent while `tools/native-desktop/ui-flows.ps1` drives the JVM desktop, then filtered by `tools/NativeMetadataTool.java`. |
| `metadata/manual/reachability-metadata.json` | Entries the agent cannot record: the modena stylesheet and its images (`com/sun/javafx/scene/control/skin/modena/**`), every compiled Direct3D shader of Prism and of the effects (`com/sun/prism/d3d/hlsl/*.obj`, `com/sun/scenario/effect/impl/hw/d3d/hlsl/*.obj`, about 310 KB; the agent records only the shaders the traced flows drew, and a shader is chosen by the effect and its size on screen, so a drop shadow at another size threw `InputStream must be non-null` in the render pass and left that part of the window blank), the application's own `*.css` and `*.png` resources, the JNI fields of the AWT image and LittleCMS classes that the PDF preview reaches through `awt.dll` and `lcms.dll`, the JNI members of the JPEG reader classes that `javajpeg.dll` calls, and the JDK's built-in ICC profiles (`sun/java2d/cmm/profiles/*.pf`) (the traced flows did not reach them before they opened an image-bearing PDF, and they stay here so that the entries do not depend on a regeneration; without them the preview of a PDF that embeds an RGB, JPEG, CMYK or ICC-based image fails; `tools/native-desktop/ui-flows.ps1` opens such a PDF and requires its preview within 30 seconds), the JNI callback `com.sun.glass.ui.Screen.notifySettingsChanged` that `glass.dll` makes when Windows reports a display or DPI change (a traced run seldom meets one, and without the entry it throws `NoSuchMethodError` on the JavaFX thread), and `org.graalvm.nativeimage.RuntimeOptions.set`, which the window uses for its heap setting. Registered by category because the agent records only what the traced flows reach and Prism picks classes by name, effect size or driver: all 212 `com.sun.prism.shader.*_Loader` classes and all 35 `com.sun.scenario.effect.impl.prism.ps.PPS*Peer` classes (created reflectively); the software pipeline that Prism falls back to when Direct3D cannot initialise (`com.sun.prism.sw`, `com.sun.pisces`, `com.sun.scenario.effect.impl.sw` and `...impl.prism.sw`, JNI-accessible with all members for `prism_sw.dll` and `decora_sse.dll`); `com.sun.javafx.geom.Path2D` (`javafx_font.dll` fills it with glyph outlines, which the software pipeline draws); and `com.sun.prism.d3d.D3DDriverInformation` (fields set by `prism_d3d.dll`). `com.sun.javafx.font.directwrite.DWRITE_SCRIPT_ANALYSIS` is also manual: `javafx_font.dll` looks it up through JNI when Prism lays out text that holds a combining mark or another complex-script character, and the traced flows never typed such text (the agent registered the other nine DirectWrite classes the DLL names but not this one). Without it the DLL printed `cacheDWRITE_SCRIPT_ANALYSISFields error: JNI exception or tmpClass == NULL` and the window aborted (exit code `0xc0000409`) as soon as Tools > Peppol code lists showed scheme 0246, whose text has a decomposed `ü`; `ui-flows.ps1` now selects that scheme. The glass window classes that native code calls back into are registered with all their members (`com.sun.glass.ui.Application`, `View`, `Window`, `Screen`, `Cursor`, `win.WinAccessible`, `win.WinApplication`, `win.WinDnDClipboard`, `win.WinMenuImpl`, `win.WinTextRangeProvider`, `com.sun.javafx.iio.jpeg.JPEGImageLoader`, `com.sun.prism.d3d.D3DPipeline`), because a traced run reaches only some of their callbacks; without `WinTextRangeProvider` a screen reader or any UI Automation client that reads a text control's text made the JavaFX thread throw `NoSuchMethodError`. The software pipeline was verified by running a diagnostic build with `-Dprism.order=sw`. |
| `resources/peppol-utils.manifest` | Manifest linked into the executable: Common Controls 6, `asInvoker`, per-monitor-v2 DPI awareness, Windows 10/11. |
| `../../build-native-desktop.cmd` | Builds the executable and its folder. |
| `../../tools/native-desktop/regenerate-ui-metadata.cmd` | Regenerates `metadata/generated`. |
| `../../tools/native-desktop/ui-flows.ps1` | UI Automation script: the main flows of the 1.8.0 window (Menu, Validate split button, Convert menu, Invoice tab with its Overview and Document cards, Validation drawer, About dialog). It feeds the tracing run and also smoke-tests a built executable; before every click it checks that the window under the pointer belongs to the app, and before every keystroke that the foreground window does, so a moved or unfocused window fails the step instead of hitting another program. `UI_FLOWS_NETWORK=1` adds the live Peppol lookup flow. |

The image is built with the worker metadata (`../native-worker/metadata`) and the desktop metadata
together. The worker's own regeneration (`tools/native-worker/regenerate-metadata.cmd`) is separate.

## JavaFX DLLs

JavaFX 27 loads its DLLs through `System.loadLibrary`. The build copies the 54 DLLs found at the root of
the shaded JAR into `javafx\` beside the executable, and refuses to continue unless the versions of
`glass.dll`, `prism_d3d.dll`, `javafx_font.dll`, and `prism_common.dll` equal `javafx.version` in the
root `pom.xml`: a JavaFX upgrade must update the DLLs and the class files together. At start-up
`NativeDesktopMain` sets `java.library.path` to that folder. The metadata carries no `*.dll` resources,
so JavaFX never extracts DLLs into a per-user cache. GluonFX is not used (it does not support JavaFX 25 or 27).

## Memory

The image's heap settings come from `../native-worker/native-image.args` (512 MB maximum heap, 32 MB
young generation) and serve both roles. The worker's command line stays exactly `--job <dir>`, so
neither role takes heap flags at run time. The window adds two settings of its own:

- At start-up `NativeDesktopMain` sets `MaxHeapFree` to 4 MB through
  `org.graalvm.nativeimage.RuntimeOptions`. The serial collector otherwise keeps about a young
  generation's worth of empty heap chunks for later allocations; the window gives them back to
  Windows instead. The young generation and maximum heap sizes cannot change once the image runs.
- `ExitOnOutOfMemoryError` from the worker's arguments also applies to the window, and GraalVM marks it
  immutable, so `RuntimeOptions.set` cannot turn it off for the window role: the native window ends with exit
  code 3 when its heap runs out. The PDF preview lets PDFBox subsample embedded images to the preview's
  resolution and caps each page raster at 4 million pixels, so that a large scan does not exhaust the heap. On
  the JVM (universal JAR) an `OutOfMemoryError` in the preview is shown as a failed render instead.
- `IdleHeapRelease` runs one full collection after the window's last busy operation or page render:
  2 s later when another application is in front, otherwise once there was no mouse or keyboard input
  for 30 s. The serial collector collects the old generation only when it fills up, so the garbage
  that opening invoices, worker operations and renders leave behind otherwise stays committed while
  the window is idle. The collection stops the window for about 30 ms after a small invoice and 80 to
  110 ms after more work, so it must not run while the user works.

Young generations of 64 and 128 MB were measured and not adopted. With 128 MB the longest pauses stayed
at 105 to 130 ms and only moved, into the scrolling of XML, while the window's private working set at the
end of the run rose from about 160 MB to about 210 MB, or 260 MB without the cap on free heap chunks.

A smaller young generation for the worker (8 or 16 MB) was measured and not adopted: it raised the
peak memory of visualization and PDF validation and made them slower. The measured figures are in
`installer/windows/README.md`.

## Build

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-desktop.cmd      # -> facturx-desktop\target\native-desktop\Fakt-utils.exe
```

Maven still runs on JDK 25 (`JAVA_HOME` or `JAVA25_HOME`). The Visual Studio C++ build tools and the
Windows SDK (`rc.exe`, `editbin.exe`) are required. A build takes about a minute and a half and peaks
near 12 GB of RAM; run one native build at a time. Other settings: `NATIVE_DESKTOP_JAR` (use an existing
shaded JAR), `NATIVE_DESKTOP_OUT`, `NATIVE_DESKTOP_CACERTS` (trust store to copy; default the JDK 25
`cacerts`), `NATIVE_DESKTOP_EXTRA_ARGS`, `VCVARS64`. The Windows installer script calls this build.

## Regenerating the UI metadata

Run `tools/native-desktop/regenerate-ui-metadata.cmd` after a change to the window, JavaFX, or a
dependency the window reaches. It runs the JVM desktop under the tracing agent through the UI flows,
so run it on an interactive Windows desktop and do not touch the mouse or keyboard for about three
minutes. Review the metadata diff, rebuild, and run the UI flows and the equivalence tests against the
new executable.

To look for a gap, build with
`NATIVE_DESKTOP_EXTRA_ARGS=--exact-reachability-metadata -R:MissingRegistrationReportingMode=Warn -H:+ParseRuntimeOptions`,
exercise the window, and read the missing-registration warnings (the `*.dll` resource warnings of
JavaFX's library loader are expected: the DLLs load from `javafx\` through `java.library.path`). Start it as
`Fakt-utils.exe -Dprism.order=sw -Dprism.verbose=true` to exercise the software pipeline; the flows of
`ui-flows.ps1` (with `UI_FLOWS_NETWORK=1` for the Peppol lookup) cover both pipelines. Only the Rhino code generator warning
may remain: Rhino's bytecode compiler must stay out of the metadata, so veraPDF uses Rhino's interpreter.

## Equivalence with the JVM worker

The executable runs the same worker code and must return identical results. The worker tests accept the
desktop executable as the native worker:

```powershell
.\mvnw.cmd -pl facturx-desktop -am test "-Dtest=NativeWorker*Test,InvoiceWorkerClientTest" -Dsurefire.failIfNoSpecifiedTests=false `
  "-Dpeppolutils.worker.nativeExecutable=$PWD\facturx-desktop\target\native-desktop\Fakt-utils.exe"
```

Any mismatch is a blocker; fix the metadata, never the test.

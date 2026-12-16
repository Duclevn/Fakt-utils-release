# Windows installer build

The Windows release uses two stages. `build-desktop-proguard.cmd` first creates
and verifies the ProGuard universal JAR and its two sidecars. Then
`build-desktop-windows-installer.cmd` validates and reuses those three files,
builds the native desktop with `build-native-desktop.cmd`, and packages it into
one 64-bit Inno Setup installer (`SetupArchitecture=x64`), which runs only on
x64-capable Windows. The installer wrapper does not rebuild or rewrite the
universal artifact or its sidecars.

The installer ships no Java runtime and no JAR. `Fakt-utils.exe` is one
GraalVM native-image executable that is both the JavaFX window and the invoice
worker: the desktop starts a copy of itself as `Fakt-utils.exe --job .` for
every inspection, validation, conversion, visualization, and
Peppol lookup job. There is no JVM worker on Windows; the universal JAR (Java
25) remains the alternative for machines where the native executable cannot run.

## Prerequisites

- JDK 25, selected through `JAVA25_HOME` when more than one JDK is installed.
  Maven runs on it; it never runs on GraalVM;
- GraalVM Community 25 in `GRAALVM_HOME` and the Visual Studio C++ build tools
  with the Windows SDK (`rc.exe`, `editbin.exe`); the build finds `vcvars64.bat`
  through `vswhere` or takes it from `VCVARS64`. A native desktop build takes
  about a minute and a half and peaks near 12 GB of RAM, so run one native build
  at a time;
- Inno Setup 7 (7.1.0 is the version used by CI), installed from
  <https://jrsoftware.org/isdl.php> or with
  `winget install --id JRSoftware.InnoSetup.7`. The script locates `ISCC.exe`
  in the `Inno Setup 7` folder under Program Files, Program Files (x86), or
  `%LOCALAPPDATA%\Programs`, then on `PATH`, or accepts its full path in
  `INNO_SETUP_COMPILER`. It rejects any other compiler, including a
  side-by-side Inno Setup 6.

## Build

Run the ProGuard universal build first, from the repository root:

```powershell
$env:NO_PAUSE = "1"
.\build-desktop-proguard.cmd
```

This stage must leave these validated prerequisite files in `build\`:

- `fakt-utils-<version>.jar`;
- `fakt-utils-<version>.jar.sha256`;
- `fakt-utils-<version>.jar.build.json`.

The installer stage checks the checksum, sidecar filename, metadata version,
artifact name, size, SHA-256, Git commit, and dirty-worktree state against the
current repository before it removes stale output. Run it only after the first
stage succeeds:

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-desktop-windows-installer.cmd
```

The installer stage preserves the three universal prerequisite files, removes
stale installer sidecars and other unexpected `build\` contents, cleans Maven,
builds the native desktop, and then leaves the two public artifacts and their
verified SHA-256/build metadata sidecars directly inside `build\`:

- `fakt-utils-<version>.jar` — the ProGuard universal JAR for Windows,
  Linux, and macOS (created by the first stage);
- `Fakt-utils-<version>-windows-x64-setup.exe` — the Windows installer.
- Each artifact also has `.sha256` and `.build.json` sidecars. The universal
  sidecars are retained from the first stage; the installer sidecars are
  created by the second stage.

No ZIP, application directory, or Maven `target` directory is retained by the
successful command. End users download one EXE, run it, and use the Start
Menu/Desktop shortcuts. Upgrades reuse the same Inno `AppId` and install over
the existing version.

## The native desktop

`build-native-desktop.cmd` builds the original shaded JAR with the default
Maven profile (never the ProGuard output) and compiles
`com.facturxutils.desktop.NativeDesktopMain` with native-image. The same
command line serves both roles: `--job <dir>` runs the worker, anything else
opens the window. It also:

- links the icon (`installer\windows\peppol-utils.ico`), the version
  information and a manifest (Common Controls 6, `asInvoker`, per-monitor-v2 DPI
  awareness, Windows 10/11) through `rc.exe` and `-H:NativeLinkerOption`
  (`tools\native-desktop\make-resources.ps1`);
- marks the executable as a Windows GUI program with `editbin /SUBSYSTEM:WINDOWS`;
- stages the folder (`facturx-desktop\target\native-desktop`):
  `Fakt-utils.exe`; `javafx\`, the 54 OpenJFX DLLs taken from the shaded JAR,
  which the build refuses to use unless `glass.dll`, `prism_d3d.dll`,
  `javafx_font.dll`, and `prism_common.dll` carry the JavaFX version that the
  root `pom.xml` compiled against (`tools\native-desktop\stage-javafx.ps1`);
  the shim and JDK DLLs native-image emits (`java.dll`, `jvm.dll`, AWT, font,
  image, and colour libraries for PDF rendering); and `cacerts`, the JDK 25
  trust store, because a native image has no `java.home`;
- runs `tools\native-desktop\smoke-image.ps1`: the executable exists and
  carries the version information, the JavaFX DLLs are present, `cacerts`
  exists, and `Fakt-utils.exe --job <missing directory>` exits with code 2
  within 15 seconds.

At start-up the executable points `java.library.path` at `javafx\` beside it
and the TLS trust store at `cacerts`, so JavaFX loads its DLLs from the
installation. GluonFX is not used (it does not support JavaFX 25 or 27).

The reachability metadata of the image is the worker metadata
(`facturx-desktop\native-worker\metadata`) plus the window metadata
(`facturx-desktop\native-desktop\metadata`); see
`facturx-desktop\native-desktop\README.md`. Neither opening an invoice nor a Peppol
lookup raises a Windows Firewall prompt on the first start from a new installation
path: the lookup sends its NAPTR DNS query over TCP, an outbound connection only.
Only a network that blocks DNS over TCP makes the lookup repeat the query over UDP,
which dnsjava sends from a socket bound to the wildcard address; Windows then asks
once about `Fakt-utils.exe`.

If the executable cannot start its worker (for example, an endpoint-protection
policy blocks it), the desktop reports that the native component could not
start and suggests reinstalling or using the universal JAR. It does not retry
on a JVM.

## Installed layout and upgrades

Setup copies the staged folder into `{app}`. Before that it deletes the folders
and files of earlier layouts (`[InstallDelete]`): `app`, `runtime`,
`native-worker`, `javafx`, `Peppol-utils-worker.exe`, and the jpackage `.cfg`
and `.ico` files. Since 2.4.0 (the rename from Peppol-utils to Fakt-utils) it also
deletes `Peppol-utils.exe` and the `Peppol-utils.lnk` shortcuts of the Start menu and
the desktop (the all-users folders: setup has always run in administrative install mode). The `AppId` is unchanged, so setup upgrades an
installed Peppol-utils in place and, with `UsePreviousAppDir` at its default, keeps its
folder (for example `C:\Program Files\Peppol-utils`); only a new install goes to
`{autopf}\Fakt-utils`. `installer\windows\peppol-utils.iss` keeps its file name. Without this, an upgrade keeps files that the new version no
longer ships. The user's preferences are stored by the Java preferences
API outside the installation folder and survive an upgrade.

## Installed size

Measured for the new layout on Windows x64 (bytes of file content, with the
uninstaller):

| Item | Native desktop (this layout) | Previous jpackage layout |
| --- | --- | --- |
| Setup program | 52,949,586 bytes (50.5 MiB) | 135.7 MB |
| Installed folder (with `unins000.exe`) | 288,254,382 bytes (274.9 MiB); `Fakt-utils.exe` is 272,941,056 bytes | 378.7 MB |
| Window on screen after launch | about 0.25 to 0.31 s (five runs) | about 1.0 s |
| Idle working set, 10 s after launch (before the window heap settings below) | about 126 MB | not recorded |
| Working set after the UI flows (XML, PDF, validate, Visualize, conversions; before the window heap settings below) | about 210 MB (peak 315 MB) | about 208 MB settled |

The window time is until the process owns a top-level window; the JavaFX scene
may paint a moment later. The memory figures are the working set of the window
process on a 200% display scale; the worker is a separate process that exists
only while an operation runs.

Since then the window caps the free heap it keeps and runs one full garbage
collection when it turns idle (see `facturx-desktop/native-desktop/README.md`).
Measured on Windows x64 with a scripted workflow (start, open a standalone UBL
invoice, Visualize, Validate, open a Factur-X PDF with an embedded image and its
preview, Validate, then 30 s idle), three runs of each build, in MB. "Before" is
the earlier build with only the PDF preview fix added, because without it the
preview of that PDF never finished. Private
working set is the "Memory" column of Task Manager; working set adds pages shared
with other processes, such as DLLs and the mapped executable.

| Window process | Before: private (working set) | After: private (working set) |
| --- | --- | --- |
| Idle, 10 s after launch | 56 to 57 (126) | 41 to 42 (110 to 111) |
| After opening the XML invoice | 96 to 97 | 61 to 62 |
| After the PDF preview | 159 to 178 | 140 |
| Settled, 30 s after the last operation | 145 to 167 (272 to 294) | 105 to 108 (233 to 235) |

The worker is unchanged: up to about 75 to 100 MB of private working set for
0.3 to 1 s per operation; the highest window-plus-worker sum fell from about
236 to 258 MB to about 222 to 236 MB.

The installer uses a 256 MB LZMA2 dictionary (`LZMADictionarySize`). Setup
needs 256 MB of memory to unpack, and the Inno Setup compiler about 3 GB.

## Smoke-testing the application folder

Running the installer replaces an existing installation, because every build
shares one AppId. To smoke-test a build without installing it, set
`KEEP_APP_IMAGE_DIR` to a folder that does not exist yet, outside the
repository; the script copies the finished application folder there before it
cleans up. Start `Fakt-utils.exe` from that copy. To exercise the installer
itself, compile `peppol-utils.iss` with a different `AppId`,
`PrivilegesRequired=lowest`, and a scratch `DefaultDirName`, so that a real
installation is untouched.

## Windows signing

The [public release workflow](../../.github/workflows/release.yml) builds from a version tag. By default the Windows downloads have GitHub provenance and no Authenticode signature. Optional SignPath signing requires Foundation approval, a connected project, a signing policy, artifact configurations for the app and installer, and a `SIGNPATH_API_TOKEN` secret. Configure the `SIGNPATH_*` variables named in the workflow before setting `SIGNPATH_ENABLED` to `true`. The workflow signs the executable before packaging and signs the installer before hashing and attesting it.

For local builds the batch wrapper can use Windows SignTool. Setting `RELEASE_MODE=1` requires a clean Git worktree and a verified installer signature. Partial signing
configuration is rejected in every mode. Keep certificates and private keys
outside the repository. The lower-level `REQUIRE_SIGNED_RELEASE=1` and
`REQUIRE_CLEAN_RELEASE=1` guards remain available for focused automation.

```powershell
$env:SIGNTOOL_EXE = "C:\Program Files (x86)\Windows Kits\10\bin\x64\signtool.exe"
$env:SIGN_CERT_SHA1 = "certificate-thumbprint-without-spaces"
$env:RELEASE_MODE = "1"
.\build-desktop-windows-installer.cmd
```

The script signs with SHA-256, applies an RFC 3161 timestamp, and verifies the
signature. With the same configuration it first signs every unsigned binary of
the application folder (`Fakt-utils.exe`, the `java.dll` and `jvm.dll` shims
native-image generates, and the OpenJFX DLLs) and verifies them before the
smoke test and Inno Setup run, so SmartScreen and endpoint protection see a
signed executable. The JDK DLLs keep their original signatures
(`tools\native-desktop\sign-native-desktop.ps1`).

## License files

`LICENSE`, `NOTICE` and `legal/THIRD-PARTY-NOTICES.txt` ship beside `Fakt-utils.exe` in the native folder, installer and MSIX. Inno Setup displays the Apache License 2.0 and removes the previous agreement on upgrade. The desktop and CLI JARs carry all three files under `META-INF/legal/`.

After a dependency change, run `.\mvnw.cmd -q -pl facturx-desktop -am compile` and then `.\tools\legal\generate-third-party-notices.ps1` and review the diff. The script reads each library's POM license, picks the license for dual-licensed libraries (veraPDF: MPL-2.0; RichTextFX: BSD-2-Clause), collects the NOTICE files of the JARs and stops on a license it has not been taught, so a new license is reviewed by a person. The license texts are in `legal\licenses`. The static sections (native runtime, JavaFX, rule sets, code lists) are in the script.

## Microsoft Store package (MSIX)

`installer\windows\msix\build-msix.ps1` packs the native desktop folder
(`facturx-desktop\target\native-desktop`, from `build-native-desktop.cmd`) as
`Fakt-utils-<version>.0-x64.msix` with `makeappx.exe` from the Windows SDK. The manifest
(`AppxManifest.template.xml`) declares a full-trust desktop app (`runFullTrust`) and lists it
under `Open with` for `.pdf` and `.xml` (the file is passed as the only argument; it does not become
the default app). The package is unsigned: the Store signs a submitted MSIX itself. `IdentityName` and
`Publisher` default to placeholders and must be replaced with the values Partner Center shows for the
reserved name. The package `DisplayName` (in `AppxManifest.template.xml`, twice) is `Fakt-utils`: before the upload the owner must reserve **Fakt-utils** in Partner Center (Product management > Manage app names), because the package `DisplayName` must match a reserved name. The Identity Name `LeMinhDuc.Peppol-utils` and the Publisher stay as Partner Center assigned them for the first reservation. `-SelfSign` signs a test package with a self-signed certificate, which installs only
after an administrator trusts it; `-KeepStage` keeps the staged folder so that
`Add-AppxPackage -Register <OutputDir>\stage\AppxManifest.xml` can install it loose in Developer
Mode without a signature or administrator rights. The logos are scaled from
`peppol-utils-logo-1024.png`. The 44x44 logo also comes in `targetsize` sizes from 16 to 256 px, each with the
`altform-unplated` and `altform-lightunplated` forms, indexed by a `resources.pri` that `makepri.exe` builds;
without them Windows draws the taskbar, Start list and `Open with` icon on a plate of the accent colour. The MSIX is not part of the release scripts' six `build\` files.

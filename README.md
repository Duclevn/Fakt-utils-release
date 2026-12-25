# Fakt-utils 2.4.9

Open, visualize, validate, edit and convert e-invoices offline. Create test invoices, look up Peppol participants by ID or search the Peppol Directory by name, all within the app.

[Full user guide](docs/guide/README.md) · [Install](#install) · [Rust version (alpha)](#rust-version-alpha) · [Verify a download](#verify-a-download) · [Appearance](#appearance) · [Check an invoice](#check-an-invoice) · [Convert](#convert) · [Create a test invoice](#create-a-test-invoice) · [Peppol lookup](#peppol-lookup) · [Privacy](#privacy) · [Open source](#open-source) · [For developers](#for-developers) · [Release notes](README-RELEASES.md)

![The command palette lists invoice actions above the preview. Overview highlights the buyer, and Peppol lookup lists the buyer’s supported document types in Test.](docs/images/invoice-tab.png)

*Press `Ctrl+Shift+P` (`Cmd+Shift+P` on Mac) to open the command palette.*

## Install

**Windows x64** — [Get Fakt-utils from Microsoft Store](https://apps.microsoft.com/detail/9n5h0wng3qsj) or run this in a terminal. No separate Java installation needed.

```shell
winget install Fakt-utils
```

**macOS (Apple Silicon), Linux (x64 or ARM64) and Windows x64** — [Download the universal JAR](https://github.com/Duclevn/Fakt-utils-release/releases/download/v2.4.9/fakt-utils-2.4.9.jar). With Java 25.0.5.1 or newer, run this in the download folder:

```shell
java -jar fakt-utils-2.4.9.jar
```

For command-line use, build the CLI JAR from source as the [development guide](docs/DEVELOPMENT.md#cli) describes.

More: [Installation and updates](docs/guide/install.md) · [Command line](docs/guide/cli.md)

## Rust version (alpha)

Fakt-utils is also being rewritten in Rust: the same app, without Java and with much less memory. It can be installed beside the Java version.

> [!WARNING]
> The Rust version is still in its alpha phase and meant for testing. For real invoices, use the version above and check important results with it.

| System | Download R2.4.9-Alpha2 |
| --- | --- |
| **Windows** x64 | [Rust-fakt-utils-R2.4.9-Alpha2-windows-x64-setup.exe](https://github.com/Duclevn/Fakt-utils-release/releases/download/R2.4.9-Alpha2/Rust-fakt-utils-R2.4.9-Alpha2-windows-x64-setup.exe) |
| **macOS** 12 or newer, Apple Silicon | [Rust-fakt-utils-R2.4.9-Alpha2-macos-arm64.dmg](https://github.com/Duclevn/Fakt-utils-release/releases/download/R2.4.9-Alpha2/Rust-fakt-utils-R2.4.9-Alpha2-macos-arm64.dmg) |
| **Linux** x64, Debian or Ubuntu | [Rust-fakt-utils-R2.4.9-Alpha2-linux-x64.deb](https://github.com/Duclevn/Fakt-utils-release/releases/download/R2.4.9-Alpha2/Rust-fakt-utils-R2.4.9-Alpha2-linux-x64.deb) |

These installers are not signed yet, so Windows and macOS warn before the first start.

More: [Install the Rust version](docs/guide/rust.md) · [Report a problem](https://github.com/Duclevn/Fakt-utils-release/issues)

## Verify a download

On the [release page](https://github.com/Duclevn/Fakt-utils-release/releases), download the JAR and its matching `.sha256`. In the download folder, substitute the actual filename, such as `fakt-utils-2.4.9.jar`, for `FILE` below.

1. Calculate the SHA-256 with `Get-FileHash -Algorithm SHA256 .\FILE` in PowerShell, `shasum -a 256 FILE` on macOS or `sha256sum FILE` on Linux. Compare all 64 digits with the sidecar. Letter case does not matter.
2. For releases built from a public source tag, use the [GitHub CLI](https://cli.github.com/) to verify the build provenance. Sign in with `gh auth login` if needed.

   ```shell
   gh attestation verify FILE --repo Duclevn/Fakt-utils-release
   ```

   Look for a successful verification from `.github/workflows/release.yml` for the version you chose, or from `rust-preview.yml` for the Rust version. The checksum detects a changed download. The attestation ties the file to a build in this repository.

Stop before opening the file if the digest differs or verification fails. Older releases may have no attestation. These instructions apply to GitHub downloads only. Microsoft Store and winget install the Store package, which Microsoft signs.

## Appearance

Use the globe menu (Alt+L on Windows and Linux) to choose English, French, German, Spanish or Dutch. Confirm the restart to reopen the invoice in the selected language.

Choose `Tools` > `Appearance` or use the theme button in the title bar. The choices are Light, Dark, Dimmed and Christmas. In Christmas, turn off `Falling snow` to stop the snow and twinkling lights. When you zoom in on a PDF, pause after scrolling to let the preview sharpen.

More: [Keyboard and appearance](docs/guide/keyboard-and-appearance.md)

## Check an invoice

1. Choose **Open invoice** and select a Factur-X / ZUGFeRD PDF or a CII or UBL `.xml` file. No file handy? [Create a sample](#create-a-test-invoice).
2. Click **Validate** (`F5`). **Auto** selects the rules for your invoice.
3. Select a finding to see where to edit the **XML**. In this example, the seller’s name is missing. After editing, choose **Validate again**.

Use **Print** (Ctrl+P) in Original PDF or Visualize from XML to print the displayed PDF on the selected paper.

![Selecting BR-06 highlights where the seller’s name belongs in the XML.](docs/images/missing-element-ghost-line.png)

In a PDF saved from **Visualize from XML**, only HTTP, HTTPS and email addresses can become links to supporting documents.

> [!IMPORTANT]
> Choose **File → Save as** to keep the original. **Save changes** replaces it without a backup.

More: [Open and view](docs/guide/open-and-view.md) · [Validate](docs/guide/validate.md) · [Edit and save XML](docs/guide/edit-xml.md)

## Convert

Use **Convert** to switch between UBL and CII or create a Factur-X / ZUGFeRD PDF. For German public buyers, **To ZUGFeRD XRECHNUNG PDF** requires an invoice that meets XRechnung 3.0.

Review any missing values and validate the result before sharing it.

More: [Conversion requirements](docs/guide/convert.md)

## Create a test invoice

Choose **File → New test invoice (beta)**. Pick a country and format. Try adding a discount and watch the totals change. **Create and open** saves and validates the sample. The companies are fictional.

![A French test invoice with editable lines, fictional companies and a live total.](docs/images/new-test-invoice.png)

More: [Test invoice options](docs/guide/test-invoice.md)

## Peppol lookup

Choose **Peppol lookup** beside **Buyer** or **Seller** in **Overview**. In **XML**, you can also right-click a selected ID and choose **Peppol lookup**.

![The XML context menu adds the 9930 scheme prefix to the selected value for Peppol lookup.](docs/images/xml-peppol-lookup.png)

To search without an invoice, open **Tools → Peppol lookup** (`Ctrl+L` or `Cmd+L` on Mac), type your query and press `Enter`. Press `Esc` or the same shortcut again to close it.

| Look up a participant | Search the Directory |
| --- | --- |
| Enter a **participant ID** to check registration and supported documents live in **Production** and **Test**. | Enter a **name or VAT number** to find matches. The Directory can lag behind. Open a result to check it live. |
| ![Sample buyer registration in Test with the ID hidden.](docs/images/peppol-lookup.png) | ![Sample Test Directory matches with participant IDs hidden.](docs/images/peppol-directory-search.png) |

*The screenshots use fictional companies and simulated Test results.*

More: [Peppol lookup, Directory and code lists](docs/guide/peppol.md)

## Privacy

Invoices stay on your computer. If you share a sample, use **Tools → Save anonymized copy** and review it first. Amounts, dates and item names stay visible.

<details>
<summary>What goes online?</summary>

Only these actions use the network, and only when you start them.

- **Participant lookup** sends a hash of the ID through DNS and the ID to the participant’s Peppol service. Certificate checks download revocation lists over plain HTTP. Those servers see your IP address.
- **Directory search** sends your text, filters and page number to `directory.peppol.eu` and `test-directory.peppol.eu`.
- **Check for updates** asks GitHub for the latest version. GitHub sees your IP address.

</details>

More: [Privacy and local storage](docs/guide/privacy.md) · [Anonymized copies](docs/guide/edit-xml.md#save-an-anonymized-copy)

## Open source

Fakt-utils is available under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE) and the [third-party notices](legal/THIRD-PARTY-NOTICES.txt) for attribution and license details.

GitHub Actions builds the universal JAR from the public release tag and provides its SHA-256 file and build provenance attestation. [Verify a download](#verify-a-download) before opening it.

Read the [contributing guide](CONTRIBUTING.md), the [code signing policy](docs/CODE_SIGNING_POLICY.md) or [report a security issue privately](SECURITY.md).

## For developers

Use the included Maven Wrapper with JDK 25.0.5.1 or a later JDK 25 update. On macOS and Linux, replace `.\mvnw.cmd` with `./mvnw`.

Run the tests with `.\mvnw.cmd clean test`. Build and start the desktop app with `.\mvnw.cmd -pl facturx-desktop -am package` and `java -jar facturx-desktop\target\fakt-utils-2.4.9.jar`.

- `facturx-core` provides the Java API for invoice processing and Peppol lookup.
- `facturx-desktop` contains the JavaFX application.
- `facturx-cli` provides the command-line interface with JSON output.

[Development guide](docs/DEVELOPMENT.md) · [Validation architecture](docs/VALIDATION_ARCHITECTURE.md) · [ProGuard builds](docs/PROGUARD_PRODUCTION_BUILD.md) · [Windows installer](installer/windows/README.md)

---

[Latest release](https://github.com/Duclevn/Fakt-utils-release/releases/latest) · [Report a problem](https://github.com/Duclevn/Fakt-utils-release/issues) · [Apache License 2.0](LICENSE) · [Third-party notices](legal/THIRD-PARTY-NOTICES.txt)

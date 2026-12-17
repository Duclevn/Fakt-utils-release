# Install Fakt-utils

Choose a desktop download or the command-line JAR and learn how to check for updates.

| To use | Choose | Java to install separately |
| --- | --- | --- |
| Desktop on Windows x64 | Windows installer or Microsoft Store | None |
| Desktop on macOS (Apple Silicon), Linux (x64 or ARM64) or Windows x64 | Universal JAR | Java 25.0.5.1 or newer |
| Command line | CLI JAR | Java 21 or newer |

## Install or upgrade on Windows

1. Use the [download links](../../README.md#install) to get `Fakt-utils-2.4.7-windows-x64-setup.exe`.
2. [Verify the download](../../README.md#verify-a-download) before opening it. An unsigned installer may trigger a SmartScreen warning. If verification fails, stop.
3. Run setup with administrator rights. Read the license and choose the installation folder. A new installation defaults to `C:\Program Files\Fakt-utils`.
4. Choose whether to create a desktop shortcut. Finish setup and start **Fakt-utils** from the Start menu.

Run setup again to upgrade in place. It keeps your preferences and normally reuses the installation folder. If upgrading Peppol-utils, that folder can still be named `Peppol-utils`. Setup removes the old executable and shortcuts.

To uninstall the setup version, select **Fakt-utils** in the Windows list of installed apps and uninstall it. The installation folder also contains `unins000.exe`.

## Install from Microsoft Store

1. Open the [Fakt-utils listing](https://apps.microsoft.com/detail/9n5h0wng3qsj) on Windows x64.
2. Install the app through the Store. GitHub checksum and attestation instructions apply only to files downloaded from GitHub.

## Run a JAR

1. Download the [desktop or CLI JAR](../../README.md#install) and [verify it](../../README.md#verify-a-download).
2. Open a terminal in the download folder. Run `java -version` and compare the version with the table.
3. For the desktop, run `java -jar fakt-utils-2.4.7.jar`. To open a file at startup, append its path, for example `java -jar fakt-utils-2.4.7.jar "invoice 42.xml"`.
4. For the [command line](cli.md), run `java -jar fakt-utils-cli-2.4.7.jar --help`.

## Check for updates

1. Choose **About** > **Check for updates**. This contacts GitHub only when you ask. It does not download or install an update.
2. If a newer version is available, choose **Open the download page** or, for the Store version, **Open the Store page**. The Store may offer the release a few days later.
3. Choose **Not now** to leave the update for later.

See [Troubleshooting](troubleshooting.md) if the app or an invoice will not open.

[Back to the guide](README.md)

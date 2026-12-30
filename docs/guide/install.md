# Install Fakt-utils

Choose how to install the desktop app, use the command line and check for updates.

| To use | Choose | Java to install separately |
| --- | --- | --- |
| Desktop on Windows x64 | Microsoft Store or winget | None |
| Desktop on macOS (Apple Silicon), Linux (x64 or ARM64) or Windows x64 | Universal JAR | Java 25.0.5.1 or newer |
| Command line on the same systems | Universal JAR | Java 25.0.5.1 or newer |

## Install on Windows

Both ways install the same Microsoft Store package for your Windows account. Microsoft signs it, administrator rights are not needed, and the Store keeps it up to date.

### From Microsoft Store

1. Open the [Fakt-utils listing](https://apps.microsoft.com/detail/9n5h0wng3qsj) on Windows x64.
2. Choose **Get** or **Install**, then start **Fakt-utils** from the Start menu.

### With winget

1. Open Windows Terminal or PowerShell.
2. Run this command and accept the Store agreements when winget asks for them:

   ```shell
   winget install Fakt-utils
   ```

   If winget ever lists more than one match, use the Store ID instead: `winget install --id 9N5H0WNG3QSJ`.
3. Start **Fakt-utils** from the Start menu.

To update with winget, run `winget upgrade Fakt-utils`. To remove the app, run `winget uninstall Fakt-utils` or uninstall **Fakt-utils** from the Windows list of installed apps.

### Move from the Windows installer

Earlier releases also offered a Windows installer (`Fakt-utils-<version>-windows-x64-setup.exe`). New releases do not. To move to the Store version, uninstall **Fakt-utils** (or **Peppol-utils**) from the Windows list of installed apps, then install it from Microsoft Store or with winget.

## Run the universal JAR

1. Download the [universal JAR](../../README.md#install) and [verify it](../../README.md#verify-a-download).
2. Open a terminal in the download folder. Run `java -version` and compare the version with the table.
3. Start the app:

   ```shell
   java -jar fakt-utils-2.5.3.jar
   ```

   To open a file at startup, append its path, for example `java -jar fakt-utils-2.5.3.jar "invoice 42.xml"`.

## Use the command line

The universal JAR also runs the command line. Add a command and no window opens, for example `java -jar fakt-utils-2.5.3.jar validate invoice.xml`. See [Use the command line](cli.md).

The Microsoft Store version has the window only. For Java 21, build the separate CLI JAR from source as the [development guide](../DEVELOPMENT.md#cli) describes.

## Check for updates

1. Choose **About** > **Check for updates**. This contacts GitHub only when you ask. It does not download or install an update.
2. If a newer version is available, choose **Open the Store page** for the Store version or **Open the download page** for the JAR. The Store may offer the release a few days later.
3. Choose **Not now** to leave the update for later.

To see what changed in each version, choose **About** > **About Fakt-utils** and open **Change log**. The list is in English and needs no network access. The same page links to the website, [fakt-utils.com](https://fakt-utils.com/).

See [Troubleshooting](troubleshooting.md) if the app or an invoice will not open.

[Back to the guide](README.md)

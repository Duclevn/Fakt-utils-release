# Install the Rust version (alpha)

The Rust version is Fakt-utils rewritten without Java. It is still in its alpha phase: use it to try it out, and check important results with the [Java version](install.md). Both can be installed side by side.

Its versions carry the number of the Java version they follow, with an `R` in front: `R2.4.9-Alpha2` is the second alpha of the Rust version of 2.4.9. Get the files from the [README](../../README.md#rust-version-alpha) or the [releases page](https://github.com/Duclevn/Fakt-utils-release/releases), and [verify them](../../README.md#verify-a-download).

## Windows x64

1. Run `Rust-fakt-utils-<version>-windows-x64-setup.exe`. It installs for your Windows account and needs no administrator rights.
2. The installer is not signed yet. If Windows says it protected your PC, choose **More info**, then **Run anyway**.
3. Start **Fakt-utils** from the Start menu. If another program already has a shortcut of that name, this one is called **Fakt-utils (Rust)**.

To remove it, uninstall **Fakt-utils** from the Windows list of installed apps.

## macOS 12 or newer, Apple Silicon

1. Open `Rust-fakt-utils-<version>-macos-arm64.dmg` and drag **Fakt-utils** to **Applications**.
2. Start it. The app is not notarized by Apple yet, so macOS blocks the first start.
3. Open **System Settings** > **Privacy & Security**, choose **Open Anyway** beside Fakt-utils, and confirm.

## Linux x64

On Debian 12, Ubuntu 22.04 or newer:

```shell
sudo apt install ./Rust-fakt-utils-<version>-linux-x64.deb
```

For other distributions, unpack `Rust-fakt-utils-<version>-linux-x64.tar.gz` from the releases page and run `bin/fakt-utils-editor`.

## What to know

- **About** > **Check for updates** tells you of newer test versions. It does not download or install them.
- **Print** opens the PDF in your PDF viewer, where you print it.
- There is no command-line version, and no version for Macs with an Intel processor or for Linux on ARM64.
- The source of the Rust version is not public yet. GitHub Actions builds the installers in [this repository](https://github.com/Duclevn/Fakt-utils-release/actions/workflows/rust-preview.yml).

[Report a problem](https://github.com/Duclevn/Fakt-utils-release/issues) with the version from **About** > **About Fakt-utils**. Do not attach invoices with real data.

[Back to the guide](README.md)

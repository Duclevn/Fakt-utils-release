# Troubleshoot Fakt-utils

Resolve installation, startup, path and online lookup problems.

## SmartScreen warns about setup

An unsigned Windows installer may trigger SmartScreen. Check that the filename matches the release you chose. [Verify the checksum and provenance](../../README.md#verify-a-download) before opening the file. Stop if verification fails. The [Microsoft Store listing](install.md#install-from-microsoft-store) is another installation option.

## A JAR fails to start

1. In the same terminal, run `java -version`.
2. Check which JAR you downloaded. The desktop needs Java 25.0.5.1 or newer. The CLI needs Java 21 or newer.
3. Run the [launch command](install.md#run-a-jar) from the folder containing the file. Check that the desktop download supports your platform.

## The Windows app or a background task will not start

The Windows installation includes its native components. Installing Java separately is unnecessary. If a component cannot start, reinstall Fakt-utils or use the [universal JAR](install.md#run-a-jar). The installed app cannot switch to Java automatically.

Setup requires administrator rights. The desktop supports **Run as administrator** and systems with User Account Control turned off. Validation and conversion use a worker under the current user. Keep its [local state](privacy.md#where-local-state-lives) accessible to that account.

## Windows cannot find a file

1. Try **File** > **Open** and select the invoice directly. If a recent file moved, select its new path.
2. For a command line, quote the full path if it contains spaces. Windows short names such as `C:\Users\LONGNA~1\invoice.xml` are supported.
3. If letters arrive as look-alikes or `?`, the Windows ANSI code page may have lost characters. The desktop and CLI try to recover an existing path. Neither guesses between several matching invoices.
4. For a CLI `Ambiguous path` error, inspect the listed candidates. Give the file or folder a distinct name that the code page can represent. For `extract`, choose a new output name that cannot be mistaken for an existing one.

## Windows Firewall prompts during a lookup

Participant discovery normally uses outbound DNS over TCP. If that fails, the UDP fallback can trigger a Windows Firewall prompt. Opening or validating an invoice needs no Peppol connection. See [what a lookup sends](privacy.md#look-up-a-participant) before trying again.

## A Peppol request fails

- `LOOKUP_FAILED` means the live check could not finish. Check the connection and try again before drawing a conclusion about registration.
- `RATE_LIMITED` means the Directory returned HTTP 429. Pause before searching again. The app does not retry the request automatically.
- If a name search misses a participant, check the filters and environment. The Directory can lag behind. [Look up the full ID](peppol.md) when you know it.

For invoice problems, see [reading findings](validate.md#read-the-findings) and [save restrictions](edit-xml.md#save-an-invoice).

[Back to the guide](README.md)

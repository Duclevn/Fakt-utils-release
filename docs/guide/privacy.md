# Understand privacy and local storage

Find out which actions contact external services, what they send and where Fakt-utils keeps local state.

## Work offline

Starting the app and opening an invoice do not start network requests. Viewing, rendering, editing, validation, conversion, test invoice creation, saving and anonymization run locally. The four [CLI commands](cli.md) and the bundled Peppol code lists also work offline.

Opening the lookup panel or typing a draft sends nothing. An explicit online action can send text taken from an invoice. Review the identifier, name or selection first. Remote services can see your IP address.

## Look up a participant

A live lookup runs when you submit a participant ID, use a party's **Peppol lookup** action, run a lookup on selected XML, execute an ID query with `@` in the palette or open a Directory result.

1. The app checks Production and Test independently. The lookup worker receives the participant ID and environments. It does not receive the rest of the invoice.
2. Discovery asks DNS for a name derived from a hash of the ID in the Service Metadata Locator (SML) zone. It requests the NAPTR record over TCP first. A technical failure can trigger a UDP fallback. An unknown name is an answer and does not trigger that fallback.
3. The participant's Service Metadata Publisher (SMP) receives the ID. The app requests published document and endpoint metadata and can retrieve a Business Card. It checks the SMP's signed metadata. Matching against the open invoice happens locally.
4. Certificate revocation checking is enabled. The Java runtime downloads certificate revocation lists (CRLs) over plain HTTP from hosts named in the SMP's TLS certificates. These requests contain no invoice data. The revocation check can also use OCSP.

The app retains the displayed result when you close the panel. Each explicit lookup queries the networks again. [Connection failures](troubleshooting.md#windows-firewall-prompts-during-a-lookup) do not establish that an ID is unregistered.

## Search the Peppol Directory

A name, VAT number or other text without the participant ID pattern goes to the Directory when you submit it. This includes a text search from the XML context menu or a text query you execute with `@`.

- **Destinations** are `https://directory.peppol.eu/` for Production and `https://test-directory.peppol.eu/` for Test.
- **Search data** consists of the submitted text with repeated whitespace collapsed, the country and Billing invoice filters, and pagination parameters. The client requests 20 results per page.
- **Additional requests** occur when you ask for more results or change a filter on the displayed query. A filter change during a search can take effect when it finishes. **Search Directory** beside a party only fills the field. The name waits for **Search** or `Enter`.
- **Request limits** are 15 seconds and 4 MiB per response. The client uses the JDK resolver, follows no redirects and makes no automatic retries. A rate limit or failure is reported separately from an empty result.

Opening a result sends its identifier for a [live participant lookup](#look-up-a-participant).

## Check for updates

**About** > **Check for updates** makes one HTTPS `HEAD` request to `https://github.com/Duclevn/Fakt-utils-release/releases/latest`. It sends no query parameters, installed version or invoice data. The user agent is `Fakt-utils`.

The app reads the release version from the redirect address, compares it locally and leaves the redirect unfollowed. It downloads no update. Choosing a download, Store or other external link opens it through the operating system.

## Where local state lives

| Location | Contents |
| --- | --- |
| Java Preferences for the current user | Language, theme, falling snow, interface and editor zoom, the last open folder and recent invoice paths. These settings live outside the installation folder. |
| `~/.peppol-utils/worker-jobs` | Private working directories for background jobs. They can contain invoice copies. Here `~` means your home directory. |
| `%LOCALAPPDATA%\Peppol-utils\native-cache` | Windows cache for native libraries extracted by the universal desktop JAR. |
| `~/Library/Caches/peppol-utils/native-cache` on macOS, `$XDG_CACHE_HOME/peppol-utils/native-cache` on Linux | Equivalent library caches. The Linux base defaults to `~/.cache`. |
| The destination folder you choose | Saved invoices, exported copies and temporary files staged beside the target during a strict save. |

The app tries to remove job files after use. At startup it also tries to remove leftover job directories unchanged for at least an hour. Cleanup can fail, so treat the jobs folder as private.

## Before sharing

1. Use **Clear** under **Recent files** to remove the displayed history if needed. This leaves the files in place.
2. Check copied reports, XML and CLI output for names, identifiers and paths.
3. Use [Save anonymized copy](edit-xml.md#save-an-anonymized-copy) and review the new file. Dates, amounts, countries and item names remain visible.

[Back to the guide](README.md)

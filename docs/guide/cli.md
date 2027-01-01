# Use the command line

Use the CLI to inspect an invoice, extract embedded XML, validate a file or replace invoice XML from a script.

## Start the CLI

1. Get the [universal JAR](install.md#run-the-universal-jar) and Java 25.0.5.1 or newer. It is the same file as the desktop app: with a command it writes text and opens no window. Without one it opens the app.
2. Run `java -jar fakt-utils-2.5.5.jar --version` to identify the build.
3. Run `java -jar fakt-utils-2.5.5.jar --help` for the syntax below. Replace `fakt-utils` with `java -jar fakt-utils-2.5.5.jar`. Quote paths containing spaces.

A first argument that ends in `.pdf` or `.xml` is an invoice to open in the window. Anything else is read as a command, and an unknown one ends with an error.

```text
Usage:
  fakt-utils inspect <invoice.pdf|invoice.xml>
  fakt-utils extract <invoice.pdf> <xmlOut>
  fakt-utils validate <invoice.pdf|invoice.xml> [--rule-set-version <version>]
  fakt-utils save <invoice.pdf|invoice.xml> <editedXml>
  fakt-utils --version
```

## Inspect an invoice

```shell
java -jar fakt-utils-2.5.5.jar inspect invoice.xml
```

Use `inspect` when you need both the invoice summary and validation counts. The result includes the source path, type, format, page count, invoice ID, seller, buyer, currency and grand total. It also identifies the syntax, profile, guideline and validation rule identifier (`vesId`).

Here is a shortened result for an anonymized UBL sample. Amounts are strings.

```json
{"type":"XML","format":"Standalone XML","pages":0,"invoiceId":"ANON-ID","currency":"EUR","grandTotal":"0.00","syntax":"ubl2-invoice","fatalCount":0,"errorCount":13,"blockingCount":13,"warningCount":0}
```

## Extract the XML from a PDF

```shell
java -jar fakt-utils-2.5.5.jar extract invoice.pdf extracted.xml
```

`extract` writes the primary XML attachment without validating it. Choose a fresh output name. The command can replace an existing output file and refuses the input PDF as its destination. The JSON field `wrote` gives the absolute output path.

## Validate and choose a release

1. Run `validate` with the PDF or XML path. The CLI uses the default profile.
2. Read `blockingCount` for fatal errors plus errors. Check `warningCount` separately. The `issues` list can also contain information such as the rule selection.
3. If `ruleSet` is present, find a release in `versions`. Its matching display name is at the same position in `names`.
4. To repeat the check with that release, append `--rule-set-version` and the exact version identifier after the filename. An unavailable release is a command error. The universal JAR carries the recent releases only. The CLI JAR built from source also has the older ones.

```shell
java -jar fakt-utils-2.5.5.jar validate invoice.xml
java -jar fakt-utils-2.5.5.jar validate invoice.xml --rule-set-version 2026.5
```

The first command on the same sample gives this shortened result. Here `version` is the release used, `defaultVersion` is the one in force and `latestVersion` is the newest registered release.

```json
{
  "fatalCount": 0, "errorCount": 13, "blockingCount": 13, "warningCount": 0,
  "summary": "0 fatal errors, 13 errors, 0 warnings",
  "issues": [{"severity":"ERROR","layer":"PHIVE","code":"BR-47"}],
  "ruleSet": {"id":"eu.peppol.bis3:invoice","version":"2026.5",
    "latestVersion":"2026.11","defaultVersion":"2026.5",
    "versions":["2026.11","2026.5","2025.11"]}
}
```

Each full issue includes `severity`, `layer`, `validationLib`, `code`, `message` and `location`. Look in `artefact`, `sourceLocation`, `guidance`, `test` and `role` for further details. These can be empty.

## Replace the XML in a working copy

1. Make a copy of the original invoice. **The first path is the file that will be overwritten.** There is no backup or separate output argument.
2. For a PDF, extract its XML. For standalone XML, make another copy for editing.
3. Edit the XML and pass it as the second path. Use the command that matches your working copy.

```shell
java -jar fakt-utils-2.5.5.jar save working.pdf edited.xml
java -jar fakt-utils-2.5.5.jar save working.xml edited.xml
```

`save` checks the edited XML strictly. There is no override for errors or fatal errors. A PDF must also pass the [PDF save checks](edit-xml.md#save-an-invoice). Success returns `wrote` and the four validation counts.

## Handle results in scripts

| Exit code | What to read |
| --- | --- |
| `0` | One JSON object on standard output for a completed operation. A completed validation can report errors. Help and version print plain text. |
| `2` | A JSON error on standard error. Check arguments, paths, the chosen release and write permissions. A failure to write standard output also gives this code. |

For example, `java -jar fakt-utils-2.5.5.jar extract` without paths returns exit code 2 and the following error.

```json
{"error":"Missing required argument."}
```

Parse JSON before displaying names or paths. The CLI escapes non-ASCII characters as Unicode escapes. See [Windows path problems](troubleshooting.md#windows-cannot-find-a-file) if a name is ambiguous.

[Back to the guide](README.md)

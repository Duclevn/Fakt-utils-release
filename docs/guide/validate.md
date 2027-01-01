# Validate an invoice

Check the selected invoice against its declared rules, compare rule releases and locate errors in the XML.

## Run a check

1. [Open the invoice](open-and-view.md) and select the source or a converted tab.
2. Choose **Validate · Auto** or press `F5`. The shortcut uses the currently selected profile. To change profiles, open the arrow on **Validate** and choose one. The check starts immediately.
3. Read the result below the document. Use **Show validation** to expand a closed panel. Drag the grip or the empty middle of the bar to adjust its height. **Maximize** gives the results the full column height. **Restore** returns them to their usual height.
4. If you see **Validation could not run**, read the reason and use **Retry validation**. A failed run gives no verdict on the invoice.

## Choose the rules

| Choice | When to use it |
| --- | --- |
| **Auto** | Start here. This is the desktop name for the core's Default profile. It detects the syntax and declared specification. For example, a Peppol BIS Billing invoice selects Peppol rules automatically. |
| **France CTC** | Check supported invoices against additional French rules. The base check normally keeps the detected profile and its default release. |

For French Flux 1 extracts and Flux 10 reports, both choices run the same dedicated rules automatically. A CDAR message uses only **France CTC**.

### National formats

Fakt-utils recognizes these national formats from the invoice and checks them against the national rules:

| Country | Format | Syntax |
| --- | --- | --- |
| Netherlands | NLCIUS | UBL, CII |
| Romania | CIUS-RO | UBL |
| Croatia | eRačun | UBL |
| Serbia | SRBDT | UBL |
| United Arab Emirates | Peppol PINT AE | UBL |
| Austria | ebInterface | ebInterface |
| Italy | FatturaPA 1.2 | FatturaPA |
| Poland | KSeF FA(3) and FA(2) | KSeF |

**Rule set** offers the version in force, the one before it and a published version that is not in force yet, where they exist.

### ebInterface (Austria)

ebInterface is the Austrian XML format for invoices to the federal government through e-Rechnung.gv.at. Fakt-utils checks two things:

- the schema of the version the invoice declares. e-Rechnung.gv.at accepts 4.3, 5.0, 6.0 and 6.1 and recommends 6.1. Any other version stops with the error `EBINTERFACE-VERSION`.
- what e-Rechnung.gv.at asks for beyond the schema, such as the supplier number, an email address, the order reference, the delivery date and one bank account with an IBAN. These findings have codes that start with `AT-GOV-`. They are warnings, because an invoice to a company does not need them.

Fakt-utils does not recalculate the amounts of an ebInterface invoice. It follows the published requirements and is not the portal: whether the supplier number and the order exist is decided when you submit the invoice. Conversion and the anonymized copy are not available for ebInterface.

### FatturaPA (Italy)

FatturaPA is the XML format of every domestic invoice in Italy. It goes through the Sistema di Interscambio (SdI), which refuses a faulty file. A refused invoice counts as not issued. Fakt-utils checks two things:

- the schema of format 1.2. The file does not say which release it follows, so the date decides: 1.2.3, and 1.2.4 from 11 January 2027. **Rule set** offers both, and the release before them.
- the SdI checks that need only the file, such as the amount of each line, the VAT per rate, the reason for a VAT rate of zero (`Natura`) and the parties each document type allows. The codes start with `SDI-` followed by the number of the SdI, for example `SDI-00423`. They are errors, except for a date in the future and a VAT number with a wrong check digit, which are warnings.

Fakt-utils does not look up tax numbers, recipient codes or invoices that were already sent. It cannot open signed files (`.xml.p7m`) and does not check simplified invoices. If a file holds several invoices, all of them are checked and the Overview shows the first one.

### KSeF (Poland)

KSeF is the national e-invoicing system of Poland. Fakt-utils checks two things:

- the schema of the structure the invoice declares. Since 1 February 2026 KSeF takes new invoices in the structure FA(3) only, so an FA(2) invoice gets a warning. Other structures stop with the error `KSEF-VERSION`.
- what KSeF checks in the file itself: the UTF-8 encoding, processing instructions, control characters and the check digit of each NIP. A date in the future and an unusually large file give a warning. The codes start with `KSEF-`.

KSeF does not recalculate the amounts of an invoice, and neither does Fakt-utils. Permissions, duplicates and the transfer itself are checked only when you send the invoice.

Conversion and the anonymized copy are not available for FatturaPA and KSeF.

### Formats without a rule set

Other specifications that restrict EN 16931, such as CIUS-PT (Portugal), have no rule set in Fakt-utils. It checks these invoices against the EN 16931 rules. The warning `EN16931-RULES-ONLY` says that the national rules were not checked. Use the national validator for those before you send the invoice.

Other specifications without a rule set, such as Belgium's UBL.BE and Peppol PINT of other countries, still stop with an error. They can allow what EN 16931 forbids, so its rules could report false errors.

## Understand what was checked

- **Standalone XML and conversion results** use the current text, including unsaved changes. The parser disallows DTDs and external entities. The schema checks element names, order and structure before business rules run.
- **A saved hybrid PDF** gets XML checks plus Kaltblut checks of the hybrid container, including the attachment and XMP metadata, and veraPDF checks of PDF/A. Party countries can affect hybrid rules. For example, certain container errors become warnings for two German parties. PDF/A errors retain their severity.
- **A PDF with unsaved XML edits** gets an XML check using the source PDF's format. To check the finished container and pages, [save a copy](edit-xml.md#save-an-invoice) and validate the saved PDF.

If a schema check fails, the affected business rules are skipped. Fix `XSD` errors first and rerun validation. The result may then show additional findings.

## Compare releases

**Rule set** in the results names the rules that were checked, also for a passed invoice. It is a list when there are several releases and plain text when there is only one.

1. Run validation once. When several packaged releases apply, open **Rule set** in the results.
2. Choose a different release. The app runs the check again. **Rule set (older)** and **Rule set (newer)** compare your choice with the default.
3. Choose the release in force to return to the normal check. The newest release in the list can have a future start date.

The default follows the date of the check. These bundled releases can be selected before their start dates.

| Rule family | Default before the change | New default | Takes effect |
| --- | --- | --- | --- |
| Factur-X / ZUGFeRD | 1.0.9-2 / 2.5.2 | 1.10 / 2.6 | 2027-01-04 |
| Peppol BIS Billing | 3.0.22 (`2026.5`) | 3.1.0 (`2026.11`) | 2027-02-22 |
| NLCIUS UBL / CII (Netherlands) | 2.0.3.13 / 1.0.3.13 | 2.0.3.14 / 1.0.3.14 | 2027-02-22 |

With **France CTC**, the picker selects the French release. The desktop includes 1.4-04 and 1.3.1. For a Factur-X PDF, an older French release uses the corresponding CII rules for the French checks and keeps the current Factur-X base, including EXTENDED. Standalone EXTENDED-CTC-FR and CDAR use the chosen release throughout.

## Read the findings

1. Start with errors. The table groups fatal errors and errors under **Error** and shows warnings separately. Warnings alone allow a strict save. A clean run shows **No errors or warnings.**
2. Read **Code** and **Message**. Check **Element** and **Line** when available. A PDF finding may have no XML location.
3. Select a row or use the up and down arrows. When the app finds the location, it opens **XML** and shows a card below the line. For a missing element, look for a [ghost line](edit-xml.md#correct-a-missing-element).
4. Open **Technical details** on the card for the available rule evidence. Use **Next finding** or **Previous finding** to move through the list.
5. After an edit, markers dim and the report shows **Out of date**. Choose **Validate again** to check the new text.

## Filter or copy a report

- Choose a validation set to narrow the list. **All sets** restores the full list. This filter changes what you see without rerunning the checks.
- **Copy report** copies the full report. For one row, select it in the list and press `Ctrl+C` (`Cmd+C` on macOS).
- In a narrow window, look under **More validation actions** for the copy and filter controls.
- **Copy previous report** copies a stale report with the reason it is out of date. Review clipboard text for invoice details before sharing.

If a save finds blocking XML issues, choose **Review findings** to return to the results without writing the file. The [save check](edit-xml.md#save-an-invoice) uses the default rules independently of the selection above.

For rule identifiers and validation layers, see [Validation architecture](../VALIDATION_ARCHITECTURE.md).

[Back to the guide](README.md)

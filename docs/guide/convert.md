# Convert an invoice

Switch between XML syntaxes or create a hybrid PDF from the current invoice and review what changed.

## Choose a conversion

1. Select the source filename or a converted result tab. **Convert** uses the selected XML, including unsaved changes.
2. Open **Convert**. Unavailable commands explain why they cannot run.
3. Choose the command for your destination.

| Command | Input | Result |
| --- | --- | --- |
| **UBL to CII** | UBL invoice or credit note | CII XML in a new tab |
| **CII to UBL** | CII, including the XML inside a hybrid PDF | UBL XML in a new tab |
| **To Factur-X / ZUGFeRD PDF** | Standalone CII or UBL, or a converted XML tab | New hybrid PDF with a compatible profile |
| **To ZUGFeRD XRECHNUNG PDF** | CII or UBL eligible for XRechnung | New hybrid PDF carrying XRechnung 3.0 CII |

The PDF commands are unavailable on the source tab of an existing hybrid PDF. A CDAR message cannot be converted. Peppol PINT invoices, such as those of the United Arab Emirates, exist in UBL only, so the app refuses to convert them. Austrian ebInterface, Italian FatturaPA and Polish KSeF invoices cannot be converted either.

## Save a converted XML file

1. Compare the new tab with the source. Check any [missing values](#review-missing-values).
2. Choose **Validate** on the result. Correct the XML if necessary and rerun validation.
3. Choose **Save as** and give the result its own `.xml` path. Saving a conversion does not validate it automatically. The app refuses to overwrite another open document.

UBL needs at least one invoice line. A CII without lines, such as a Factur-X MINIMUM or BASIC WL invoice, cannot produce a UBL invoice. Conversion can also fail if the output does not fit the UBL schema.

## Make a hybrid PDF

Factur-X and ZUGFeRD are two names for the same hybrid format. Both PDF commands turn UBL into CII first. They draw the pages from the CII they attach to the PDF.

1. Select the XML and choose the PDF command for the required profile.
2. Choose a new output filename. If conversion succeeds, the app saves the PDF and reports any change of specification or missing UBL values.
3. Review the message before using the file. Choose **Open the PDF** to inspect the result.
4. Compare **Original PDF** with **XML** and run **Validate**. Even the XRechnung command checks only the XML before generating the PDF.

### Check the specification identifier

BT-24 declares which specification the XML follows. In UBL it is `CustomizationID`. In CII it is the ID in `GuidelineSpecifiedDocumentContextParameter`. Once the app has CII, the PDF conversion changes only BT-24 where required.

For **To Factur-X / ZUGFeRD PDF**, the result depends on that identifier.

| Declared specification | Specification in the PDF |
| --- | --- |
| Recognized Factur-X, ZUGFeRD, EN 16931 or XRechnung | Retained |
| Another EN 16931 restriction (CIUS), such as Peppol BIS Billing | EN 16931 |
| Another EN 16931 extension | Factur-X EXTENDED |
| Missing or unsupported identifier outside these profiles | Conversion refused |

The general command does not validate the invoice before producing the PDF. Keeping an XRechnung identifier alone gives no assurance that its rules pass.

### Meet the XRechnung requirements

Use **To ZUGFeRD XRECHNUNG PDF** for the German XRECHNUNG profile. It accepts EN 16931 and restrictions without extensions, including recognized XRechnung versions. It refuses extensions, MINIMUM, BASIC WL and unsupported specifications.

The command sets BT-24 to XRechnung 3.0 and checks the CII against those rules. It never supplies a missing buyer reference (BT-10), seller contact (BG-6) or other business data. If the check finds errors, read the failed rules, correct the source and try again. On success the attached XML is named `xrechnung.xml`.

## Review missing values

XML conversion can drop data even if the output validates. The desktop compares source and result values in both XML directions. For UBL to PDF it compares the UBL with the attached CII.

1. Read the list of source values missing from the result. Expand the details for a long list. A PDF warning can appear **after the file has been saved**.
2. Compare the affected entries with the source. Decide whether the result still represents the invoice correctly before sharing it.
3. If necessary, correct the XML, validate and generate a fresh result.

Both PDF commands refuse UBL containing any of the following structures because the conversion would lose information.

- Invoice or credit note sub-lines.
- References to other lines (`cac:BillingReferenceLine`) or a line referring to an earlier invoice.
- Prepayment details (`cac:PrepaidPayment`).
- References to several different preceding invoices.

[Back to the guide](README.md)

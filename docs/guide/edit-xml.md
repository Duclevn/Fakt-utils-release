# Edit and save XML

Correct invoice text, decide how to save the result and make a separate anonymized copy for review.

## Correct a missing element

1. [Validate the invoice](validate.md) and select a finding. For example, `BR-06` can indicate a missing seller name.
2. In **XML**, find the marked line and the finding card. If the app can locate a missing element, a ghost line shows where it belongs. The mark beside the line helps identify the enclosing element.
3. Enter the element and its value in the actual XML. The ghost line is a drawing and does not insert text. Keep the namespace and element order required by the schema.
4. Choose **Validate again**. If another error appears, check the updated line numbers.

## Navigate and copy text

- Click the chevron beside a line number to collapse or expand an element. The [command palette](keyboard-and-appearance.md#find-a-command) also offers **Collapse all elements** and **Expand all elements**.
- Folding keeps hidden text in searches, copies of the whole document and saved files. Jumping to a match or finding reveals the line.
- Use **Pretty print** to reformat the XML. Check for unsaved edits afterwards.
- Right-click a selection and choose **Copy** for just that text. Use **Paste** to insert clipboard text. **Copy** in the XML toolbar copies the whole document.
- For an identifier or name, check the proposed [Peppol action](peppol.md#start-from-an-invoice) before choosing it. The menu can add a scheme from the surrounding XML or offer a Directory search. Choosing the action sends the query.
- Adjust the percentage in the editor to change XML text size. Look under **More XML tools** when the toolbar is narrow.

## Find and replace

On macOS use `Cmd` in place of `Ctrl`.

1. Press `Ctrl+F` and enter text in **Find in XML**. Search matches literal text without regard to case. It can find tag names and attributes as well as values.
2. Press `Enter` for the next match or `Shift+Enter` for the previous one. Search wraps around.
3. Press `Ctrl+H` to show the replacement field. Enter the new text. **Replace** changes the selected match and moves to the next. If no match is selected, the first press selects one.
4. Use **Replace all** only after checking the matches. One undo reverses the whole replacement. Press `Esc` to close the search bar.
5. Validate the result before saving.

## Save an invoice

1. Select the source filename. Choose **File** > **Save as** and give the copy a different path to keep the original. A PDF stays a PDF and standalone XML stays XML.
2. To replace the open invoice instead, choose **Save changes** and confirm. **No backup is created.** Choose **Cancel** if you meant to make a copy.
3. The app validates the edited XML with the default rules. Errors and fatal errors block a strict save. Choose **Review findings** to inspect them or **Cancel** to stop.
4. After saving a PDF, compare **Original PDF** with **Visualize from XML**. Saving replaces the attachment and updates the container. It does not redraw the original invoice pages. To generate new pages from an XML file, [make a hybrid PDF](convert.md#make-a-hybrid-pdf).

Strict saves stage the file beside its destination and check it before replacement. If replacement fails, the app attempts to restore the original.

### Understand the exceptions

| Situation | What to do |
| --- | --- |
| You deliberately need invalid standalone XML for a test | **Save anyway** can write even syntactically invalid XML. Use a separate copy. |
| The XML in a PDF has schema, profile or business-rule errors | **Save anyway** can accept these findings. The XML must still be readable. Attachment, XMP, PDF/A-3 and other PDF safety checks must pass. |
| You selected a converted XML tab | The first save asks for a path. Converted XML is written without the source invoice's validation step. Run **Validate** yourself. |

### Handle a signed or encrypted PDF

Editing embedded XML can invalidate a PDF signature. If the app offers **Save unsigned test copy**, choose it only for testing. It removes signature fields and permissions from a separate copy. The original signed file stays unchanged. The copy needs a new signature before production use.

There is no password entry step for an encrypted PDF. If the app cannot read the invoice or its attachment, use a readable copy you are authorized to edit. **Save anyway** cannot bypass a failed PDF safety check.

### Repair a PDF container

1. Save or discard XML edits first. Select the source PDF.
2. Open **More validation actions** and choose **Repair PDF container**.
3. Choose a different output path and confirm **Create repaired copy**. The app keeps the embedded XML, rebuilds the XMP and attachment metadata and checks the staged PDF. Fix XML errors separately.

## Save an anonymized copy

1. Select the document you intend to share. The app uses the current XML, including unsaved changes.
2. Choose **Tools** > **Save anonymized copy**.
3. Choose a new path. A UBL invoice or credit note produces XML. CII can produce XML or a Factur-X PDF. For a PDF source, PDF is the initial choice.
4. Reopen the copy. Check the XML and, for a PDF, the rendered pages before sharing it.

| Replaced | Still visible |
| --- | --- |
| Party names, addresses, contacts, party and tax identifiers, bank accounts, document numbers, references, notes and attachments | Amounts, tax, currencies, countries, dates, quantities, item names and the profile |

An anonymized PDF gets new pages drawn from the anonymized XML. The app refuses a result if it detects a retained identity value. Its checks look for whole values, skip strings shorter than three characters and check identifiers only in identity fields.

In an invoice of the United Arab Emirates (Peppol PINT AE), tax numbers become fixed placeholders of the required form, such as `100000000000003`, and every emirate becomes `AUH`. The copy can then still pass the national rules.

Review the remaining content yourself. Look for names embedded in longer descriptions. An item name or a combination of dates and amounts may identify the transaction.

[Back to the guide](README.md)

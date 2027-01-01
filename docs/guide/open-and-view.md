# Open and view an invoice

Open a hybrid PDF or standalone XML, compare its views and keep track of the selected document.

## Open a file

1. Choose **Open invoice** on the start screen or **File** > **Open** in the menu. Or drag one file from the file manager into the window.
2. Select a Factur-X / ZUGFeRD `.pdf` with embedded invoice XML, or a standalone CII, UBL, ebInterface, FatturaPA or KSeF `.xml` file. All of these XML syntaxes use the same extension.
3. Check the filename above the invoice. Hover over it for the full path. A hybrid invoice opens on its PDF pages. A standalone invoice starts with a rendering of its XML.

You can drop a file anywhere in the window, on the start screen or with an invoice open. While you drag, the window names the file it will open. It takes one `.pdf` or `.xml` file at a time, leaves the file where it is and asks about unsaved edits first.

Fakt-utils accepts up to 100 MiB per source, 10 MiB per XML payload and 1,000 pages per PDF. For a file to practise with, [create a test invoice](test-invoice.md).

## Reopen or forget a file

1. Choose **File** > **Close invoice** to return to the start screen. Handle any unsaved edits before continuing.
2. Under **Recent files**, choose one of the last three paths. Hover over a filename to check its folder.
3. Use the remove button beside a file to forget that path, or **Clear** to empty the list. Both leave the invoices on disk. If a recent file has moved, open it from its new location.

## Check the document row

The filename selects the source. [Converting XML](convert.md) adds a result tab beside it. Choose the tab you want before validating, converting or saving.

- The badge shows the selected document's **Profile** when available.
- **Saved** and **Unsaved** describe the selected document. A dot marks unsaved tabs, including a new conversion that has never been written to disk.
- Use the close button on a result to keep working on the source. Save any results you need before opening another invoice.

## Read the overview

Use **Overview** to check the invoice number, date, line count and currency. Compare **Amount due** with **Grand total** and **Tax total**.

Check **Seller** and **Buyer** for names, tax identifiers, countries and electronic addresses. Use [Peppol lookup](peppol.md) only when you want an online check.

For a rule selection question, look at **XML syntax**, **Profile** and **Guideline**. **VESID** identifies the validation rule set. [Validate the invoice](validate.md) to see the release actually used.

## Compare the document views

| View in **Document** | What to look for |
| --- | --- |
| **Original PDF** | The pages supplied in the opened PDF. Compare these with the XML when checking a hybrid invoice. |
| **XML** | The invoice text, including unsaved edits. [Edit the XML](edit-xml.md) here. |
| **Visualize from XML** | Pages drawn from the selected XML. Use **Render again** to refresh the preview after edits. |

ebInterface 4.3, 5.0, 6.0 and 6.1, FatturaPA 1.2 and KSeF FA(3) and FA(2) use the same layout. Their fields without a place in it are listed by name at the party, at the line or under **Notes**. A FatturaPA file with several invoices shows them one after the other. Other versions of these formats are not drawn.

**Visualize from XML** displays tabs in invoice values as spaces. **Save PDF as** writes the rendered preview. In that PDF, only absolute `http://`, `https://` and `mailto:` references to supporting documents can become links. Other references remain visible as plain text.

The pages use the [language of the app](keyboard-and-appearance.md#language), with its way to write dates and amounts. The texts of the invoice itself are not translated. The footer names Fakt-utils. The pages of a [hybrid PDF](convert.md#make-a-hybrid-pdf) have the same language and layout, without the name of the app. A trading name that equals the party's name is shown once.

For an invoice of the United Arab Emirates (Peppol PINT AE), the pages also show the transaction types, such as `Exports`, and the kind of registration of each party, such as a trade license.

To make a hybrid invoice with XML attached, use [Convert](convert.md#make-a-hybrid-pdf).

## Print a PDF

Choose the printer icon beside the page number, **Print** in the overflow menu or command palette, or press Ctrl+P (Command+P on Mac). Choose a printer, paper, orientation and pages in the system dialog. Landscape annexes rotate to fit portrait sheets. Cancel stops the job where possible. Pages already sent to the printer may still print. Pages are centred and reduced to fit the printable area if necessary. Original PDF prints the opened PDF. Visualize from XML prints the generated PDF once ready. Switch away from XML to print.

On Linux, the print dialog needs the full Java runtime. On Ubuntu and Debian, install `openjdk-25-jre`. With `openjdk-25-jre-headless` alone, Fakt-utils prints nothing and tells you which package is missing.

## Navigate pages and adjust the layout

1. Scroll through continuous pages or choose **Previous page** and **Next page**.
2. Use **Zoom out** and **Zoom in** beside the page controls for 50% to 250% zoom. Scroll sideways if the page is wider than the view. Pause after scrolling to let the page sharpen.
3. Switch views and return to resume reading at the previous position. Drag the divider between **Overview** and **Document** to redistribute the space.

In a narrow window, **Convert** and **Validate** can move to a second row. Look for **More page controls**, **More document actions** or **More XML tools** for commands that no longer fit.

**Peppol lookup** appears alongside the document when space permits. In a narrow window it takes the place of the document and validation results. Use **Close Peppol lookup** to return. Reopening the panel restores your draft and results.

[Back to the guide](README.md)

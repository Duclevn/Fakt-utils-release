# Fakt-utils 2.5.5 release notes

- **Italian FatturaPA invoices.** Fakt-utils checks FatturaPA 1.2 invoices against the published schema and the checks of the Sistema di Interscambio (SdI) that need no register, such as VAT totals, line totals and document types. The findings carry the SdI error codes. Before, validation stopped with an error.
- **Polish KSeF invoices.** Fakt-utils checks the structures FA(3) and FA(2) against the published schema and what KSeF checks in the file itself, such as the encoding and the NIP check digit. Before, validation stopped with an error.
- **New test invoices.** **New test invoice** offers FatturaPA 1.2 for Italy and KSeF FA(3) for Poland.
- **Visualize from XML for Austria, Italy and Poland.** ebInterface, FatturaPA and KSeF invoices are drawn as readable pages in the language of the app. Fields of these formats that have no place in the layout are listed by name.
- **Rule set always shown.** The validation results name the rule set that was checked, also when it has only one version, as for ebInterface and KSeF. A passed invoice thus says which rules it meets.
- **Limits of the national formats.** As with ebInterface, conversion and the anonymized copy are not available for FatturaPA and KSeF. Signed FatturaPA files (.p7m) and simplified invoices are not supported.

---

# Fakt-utils 2.5.4 release notes

- **Austrian ebInterface invoices.** Fakt-utils opens ebInterface 4.3, 5.0, 6.0 and 6.1 and checks the schema and what e-Rechnung.gv.at asks for beyond it. Before, validation stopped with an error. Conversion and Visualize from XML are not available for this format.
- **Austrian test invoices.** **New test invoice** offers ebInterface 6.1 for Austria, and Austria's reduced VAT rate of 4.9%.
- **Corrected translations.** The unit C62 is called Stück in German, no longer Eins. About 50 other texts in German, French, Spanish and Dutch were corrected, among them the title of the UAE tax credit note and the results of a failed validation.
- **Invoice pages.** Very small quantities and prices appear in full, such as 0.0000001. Before, they could appear as 1E-7.
- **Visualize from XML and Peppol lookup.** The page no longer flickers while you resize its panel, and the edge of the Peppol lookup panel is drawn whole.

---

# Fakt-utils 2.5.3 release notes

- **Invoice pages in your language.** Visualize from XML and the pages of a new Factur-X / ZUGFeRD PDF use the language of the app: English, French, German, Spanish or Dutch. Dates, amounts, quantities, countries and units follow it too. Before, these pages were always in English.
- **New layout of the invoice pages.** The buyer, the references and the amount due stand side by side, and allowances and charges are part of the table of lines. The footer of Visualize from XML names Fakt-utils. The pages of a PDF you send to others do not.
- **Translated findings and lookup results.** The names of invoice fields in validation findings, the app's own validation notices and the result of a Peppol lookup appear in the language of the app. Rule messages keep the text of their publisher.

---

# Fakt-utils 2.5.2 release notes

- **Self-billing test invoices.** **New test invoice** offers Peppol BIS Self-Billing 3.0 invoices and credit notes for all eight countries. Before, only Belgium and France had them.
- **Command line in the universal JAR.** The JAR also runs `inspect`, `extract`, `validate` and `save`. Add a command and no window opens, for example `java -jar fakt-utils-2.5.2.jar validate invoice.xml`.
- **Website.** About links to the home page, [fakt-utils.com](https://fakt-utils.com/).

---

# Fakt-utils 2.5.1 release notes

- **Invoices of the United Arab Emirates.** Peppol PINT AE invoices and credit notes, self-billed ones too, are checked against the national rules. **Rule set** offers the current and the previous version. Before, validation stopped with an error.
- **Visualize from XML.** For these invoices, the pages say Tax invoice or Tax credit note and show the transaction types and the kind of registration of each party.
- **Save anonymized copy.** The copy of such an invoice keeps tax numbers and emirates in the required form, so it can still pass the national rules.
- **No conversion of Peppol PINT.** These invoices exist in UBL only. Fakt-utils now refuses to convert them to CII. Before, the result lost content.

---

# Fakt-utils 2.5.0 release notes

- **Drop a file to open it.** Drag a PDF or XML file from the file manager into the window, on the start screen or with an invoice open. Unsaved changes are asked about first.
- **National invoice formats.** Invoices for the Netherlands (NLCIUS), Romania (CIUS-RO), Croatia (eRačun) and Serbia (SRBDT) are checked against the national rules. **Rule set** offers the coming, current and previous version, where they exist. Other EN 16931 restrictions, such as CIUS-PT (Portugal), are checked against the EN 16931 rules, with a warning that the national rules were not checked. Before, validation stopped with an error.
- **EN 16931:2026.** Visualize from XML shows UBL and CII invoices of the 2026 edition of EN 16931. Before, it failed for UBL, and on Windows for CII too.
- **Updated libraries.** ZXing 3.6.0 draws the payment QR codes.

---

# Fakt-utils 2.4.9 release notes

- **Printing on Linux.** Without the full Java runtime, Print went to the default printer without asking. Fakt-utils now prints nothing and names the package to install (`openjdk-25-jre` on Ubuntu and Debian).

---

# Fakt-utils 2.4.8 release notes

- **Desktop language.** Choose English, French, German, Spanish or Dutch from the globe menu. Confirm the restart to reopen your invoice in the selected language.
- **Print.** Press Ctrl+P (Command+P on Mac) in Original PDF or Visualize from XML. The printer centres each page and shrinks it only when needed.
- **Change log.** About lists what changed in each version, starting with 2.4.5.
- **Page numbers.** The footer of Visualize from XML and of a new Factur-X PDF shows the page number again. Version 2.4.7 printed a placeholder there.
- **Folding arrows.** In the XML editor, the arrows stay beside their elements when you add or remove lines.
- **Updated libraries.** Validation uses phive-rules 5.1.4. RichTextFX 0.11.8 lays out folded XML faster and removes stray null characters from pasted text. ph-commons is at 12.9.4.

---

# Fakt-utils 2.4.7 release notes

- **Downloads.** The GitHub release offers the universal JAR for every system. On Windows, install Fakt-utils from Microsoft Store or with `winget install Fakt-utils`. The Windows installer and the CLI JAR are no longer published; build the CLI from source.
- **Updated validation and invoice libraries.** Validation uses phive-rules 5.1.3 with phive 13.0.3 and ph-schematron 11.2.2. Factur-X export uses Mustang 2.27.0, profile detection DDD 1.0.0, Save anonymized copy ph-redact 2.0.0, and Visualize from XML phlox 0.7.0. ph-commons, Jackson, JAXB, Apache HttpClient, Rhino and other supporting libraries take their latest patch releases.
- **Visualize from XML.** Tabs in invoice values show as spaces. In a PDF saved from the rendering, only `http://`, `https://` and `mailto:` references to supporting documents become links; other references stay readable as text.
- **Christmas start screen.** The start commands follow the same layout as in the other themes.
- **Fix for a rare crash of the Windows app.** The installed app could close while drawing a page, because of a bug in the GraalVM compiler; the build now avoids it.
- **Sharper on Windows.** The taskbar icon stays sharp at every display scale, and Windows 11 no longer draws its thin grey border around the window.

---

# Fakt-utils 2.4.6 release notes

- **A Christmas Eve start screen.** In the Christmas theme the app opens on a small market square: shops around a lit tree, a family carrying a present home, a dog, a car with a tree on its roof and Santa's sleigh over the roofs. The start commands stand in the warm sky above it, without a card.
- **A calmer Christmas title bar.** Snowy pines frame the search field and the theme button shows a snowflake. The bells and the sleigh are gone from the bar.
- **Close Peppol lookup with the same shortcut.** Press `Ctrl+L` (`Cmd+L` on macOS) again to close the panel, as `Esc` does. If you are working elsewhere in the window, the shortcut takes you back to the panel's search field.
- **Full user guide.** Each README section links to a detailed page in the [user guide](docs/guide/README.md).
- About names the tools used to develop Fakt-utils. The New test invoice tooltip counts eight countries.

---

# Fakt-utils 2.4.5 release notes

- **Open source.** Fakt-utils is now available under the [Apache License 2.0](LICENSE). About and the Windows installer show the new license. Third-party components keep their [own terms](legal/THIRD-PARTY-NOTICES.txt).
- **Verifiable downloads.** GitHub Actions builds the JARs and Windows installer from the release tag in [Duclevn/Fakt-utils-release](https://github.com/Duclevn/Fakt-utils-release). Compare each file with its `.sha256` and check its build provenance with `gh attestation verify FILE --repo Duclevn/Fakt-utils-release`. [Follow the verification steps](README.md#verify-a-download).
- **Readable stack traces.** ProGuard removes unused code while preserving original class names, source filenames and line numbers. The app’s commands and invoice processing are unchanged.
- **Run as administrator.** Under Run as administrator, or with UAC turned off, validation, conversion and every other worker task failed with "Desktop state is not owned by the current user". They now work.
- **Short Windows paths.** A file passed through a short (8.3) path such as `C:\Users\LONGNA~1\...` is found again.

Earlier releases retain their original terms and may lack attestations.

---

# Fakt-utils 2.4.4 release notes

- The PDF preview sharpens after zooming or widening the window. When a magnified page is too large to draw in full detail, the app can sharpen the part in view once scrolling stops.
- Switching between Original PDF and XML keeps the current page ready for a quick return. Ordinary edits to XML values and tags update syntax colours locally.
- The theme menu and command palette use the name `Christmas`. Snow and lights pause when their part of the window is hidden.
- The app prepares invoice controls as you open a file. The Peppol panel prepares its controls locally without sending a request.

---

# Fakt-utils 2.4.3 release notes

- Copied validation reports and findings now warn you if the XML or profile has changed. Choose `Validate again` directly in the results panel. The rule picker identifies versions older and newer than the default. Long finding codes keep their endings.
- Find and Replace moves clear of the current XML match. A dot marks each unsaved document, including the source after conversion.
- At larger zoom levels, test invoices give descriptions their own row and show date guidance beside the input. Narrow panels keep distinct code-list filters and shorter lookup tab names. XML comments are easier to read in Dark.
- Peppol lookup uses a subtle limestone tint in Light, midnight blue in Dark, graphite in Dimmed and pale green in Christmas. The Directory filter for Peppol BIS Billing 3.0 UBL invoices is now labelled `Billing invoice`.
- XML text is 10% smaller at the same zoom. Dark uses peach for XML tags to distinguish them from errors.
- Convert uses a red fill with white text in Dark and Dimmed.
- Buttons, menus and palette commands now use plain action names such as `Create and open` and `Save as`.
- New test invoice includes Austria, with fictional companies in Wien and Graz and four VAT rates.
- Participant lookup now uses the Directory’s Production and Test selector. Both registration statuses remain visible.
- Tools > Peppol lookup, its palette command and Ctrl+L open and focus the lookup panel. Screen readers distinguish its search field from the title-bar search.
- In a narrow window, validation and `Review findings` bring the findings back into view. Reopening lookup restores the previous search.
- Validation opens inside Document with up to five rows of findings. The scrollbar stops above the rounded corner. Drag the upper edge to resize the results or maximize them while keeping Overview visible.
- The result line distinguishes errors, warnings and a clean run by colour and text. The `Rule set` arrow stays beside the actions as the selected name grows to the left. Long names wrap in full.

---

# Fakt-utils 2.4.2 release notes

Fakt-utils 2.4.2 fixes three problems of 2.4.1.

- **Links no longer freeze the app.** In the Windows app, opening a web page froze the window for good: `About` > `Check for updates` > `Open the Store page` or `Open the download page`, and the links on the About page. Pages now open in your browser while the app keeps working. The Store and installed copies of 2.4.0 and 2.4.1 still have the problem, so update those from the Microsoft Store app or the download page rather than through the button.
- **A new screen or display scale no longer jumbles the window.** Plugging a monitor with another scale in or out (a 4K screen at 200%, Full HD at 125%), moving the window to it, or changing Windows' scale left the window in its old layout, with controls on top of each other, until you restarted the app. The window now follows the new scale. The fix comes from JavaFX 27.0.1.1 (the app used JavaFX 25.0.5.1).
- **Older France CTC releases for Factur-X PDFs.** `Select version` after a `France CTC` run now lists 1.3.1 for a Factur-X PDF too. France CTC has rules made for Factur-X only since 1.4-04, so 1.3.1 adds the French rules of 1.3.1 for CII invoices to today's Factur-X rules, which keep checking the PDF's XML.

The universal JAR requires Java 25.0.5.1 or newer. With Windows' `Animation effects` turned off (Settings > Accessibility > Visual effects), the app now shows no motion and no falling snow, as that setting asks; earlier versions did not see it.

---

# Fakt-utils 2.4.1 release notes

Fakt-utils 2.4.1 is ready for **ZUGFeRD 2.6 / Factur-X 1.10**, which takes effect on 4 January 2027, and serves Germany as well as France. Factur-X and ZUGFeRD are the same format under a French and a German name.

- **New rules on their start date.** The ZUGFeRD 2.6 / Factur-X 1.10 rules are included. Until 4 January 2027 the app keeps validating with the rules in force today; from that day the new ones are used without an update. You can choose them earlier under `Select version`. The same goes for every rule set, such as Peppol BIS Billing 3.1 from 22 February 2027.
- **The PDF checks follow the country.** A Factur-X / ZUGFeRD PDF is checked against the container rules of the day and the parties' countries. When the seller and the buyer are both in Germany, the German exceptions apply and some PDF findings become warnings.
- **ZUGFeRD XRECHNUNG PDFs.** `Convert` > `To ZUGFeRD XRECHNUNG PDF` makes the PDF that German public buyers take, from a Peppol BIS, EN 16931 or XRechnung invoice. It never fills anything in: if the invoice lacks what XRechnung needs, such as the buyer reference (Leitweg-ID) or the seller's contact, the app lists the rules it fails, so you can add the values in the `XML` tab and convert again.
- **Both names.** The badge reads `Factur-X / ZUGFeRD hybrid PDF`, and `Convert` > `To Factur-X / ZUGFeRD PDF` makes one.
- **More correct PDFs.** The PDFs the app makes mark the attached XML as its profile requires (`Data` for MINIMUM and BASIC WL), and an XRECHNUNG PDF names its XRechnung version.
- **A German test invoice.** `New test invoice (beta)` offers `ZUGFeRD XRECHNUNG (PDF)` for Germany.
- **Older France CTC rules.** After a `France CTC` run, `Select version` lists the France CTC releases, 1.4-04 and 1.3.1, so you can check an invoice for a platform that has not moved to the newest release. The EN 16931 rules keep their usual version, so 1.3.1 here means today's EN 16931 rules plus the French rules of 1.3.1, not the whole result that release gave on its own. Factur-X PDFs have one France CTC release.
- **Peppol lookup and French CII invoices.** A CII invoice whose business process (BT-23) is a French code such as `S1` no longer gets `No matching active endpoint`: that code is not a Peppol process, so the lookup lists the processes the receiver's SMP offers, as it does for a Factur-X PDF.
- **Peppol lookup counts PINT.** A receiver registered only for PINT (for example PINT Japan) or only for the French processes was shown without an active Billing endpoint in the summary, although the details listed one. The summary now checks the processes the code list allows for each document type.
- **A new Christmas start screen.** It now opens on a snowy village: a string of lights hangs under the title bar, snow-capped mountains and a forest stand behind coloured houses, a chapel and street lamps with lit windows, a decorated tree keeps presents under it, and a snowman in a Santa hat waves from the right. The card has a pine bough with two baubles on its corner and a Santa hat on the logo, and `Open invoice` is cranberry. `Convert` turns pine green beside the gold `Validate`.
- **Tidier XML editor.** Scrolled to the right, long lines of XML no longer show through beside the line numbers; the gutter covers them. The `Convert` menu items lose their trailing dots.
- **Older XRechnung releases become 3.0.** `To ZUGFeRD XRECHNUNG PDF` turns an invoice that names an older XRechnung release, such as 2.3, into XRechnung 3.0 and checks it against the 3.0 rules, as the PDF promises; before, the old release stayed.

The universal JAR requires Java 25.0.5.1 or newer.

---

# Fakt-utils 2.4.0 release notes

Fakt-utils 2.4.0 renames the product to **Fakt-utils** (it was called Peppol-utils until 2.3.3). Nothing else changes for users: validation, conversion, saving, Peppol lookups, your settings and your recent files are the same.

- **The name.** The Microsoft Store refused the name Peppol-utils because it made the app look as if it came from the Peppol organisation. The app is independent and not affiliated with or endorsed by OpenPeppol. Features that talk to the Peppol network keep their names (`Peppol lookup`, `Peppol Directory`, `Peppol code lists`).
- **A plainer title.** The window title reads `Fakt-utils - Check, edit and convert e-invoices`, and the About page calls the app a desktop app.
- **New file names.** The Windows program is `Fakt-utils.exe`, the setup file `Fakt-utils-<version>-windows-x64-setup.exe`, the universal JAR `fakt-utils-<version>.jar` and the command-line JAR `fakt-utils-cli-<version>.jar`.
- **Upgrading.** The Windows setup replaces an installed Peppol-utils in place and removes its old shortcuts. Settings, recent files and the `~/.peppol-utils` work folder are kept.
- **New release address.** Releases are published at `github.com/Duclevn/Fakt-utils-release`; `About` > `Check for updates` asks that address.

The universal JAR requires Java 25.0.5.1 or newer.

---

# Peppol-utils 2.3.3 release notes

Peppol-utils 2.3.3 fixes what a review of 2.3.2 found and makes a few screens clearer. Validation rules, saving and Peppol lookups are unchanged.

- **Conversions name every lost value.** A value that a conversion drops is listed even when the same text appears elsewhere in the result.
- **A safer anonymized copy.** `Save anonymized copy` never replaces a file that already exists under the name with its extension, nor a file that is open in the app.
- **The validation result stays readable.** With the Peppol lookup open, the result and its counts are no longer cut off. Code lists mark only the codes that are deprecated or removed.
- **A wrong electronic address is a warning.** When the seller's or buyer's Endpoint ID uses a scheme Peppol does not know, the Overview says so in warning colours and plain words.
- **A calmer start screen.** `With an invoice open` is a line of words, so it no longer looks like more buttons, and `Look up a Peppol participant` is called `Peppol lookup`, as everywhere else.
- **Closing the lookup tidies up.** A company name that `Search Directory` put in the search field and that you never sent is cleared, and the status line shows what it showed before.
- **Easier to read and to use from the keyboard.** Warning text is darker in Light and Christmas, and links and the `⋯` menus show where the keyboard is.
- **The command line checks its arguments.** A missing or extra argument is refused with a JSON error.

The universal JAR requires Java 25.0.5.1 or newer.

---

# Peppol-utils 2.3.2 release notes

Peppol-utils 2.3.2 reports schema errors that were missed, shows more about the seller and the buyer, and adds a right-click menu to the XML. Conversion, saving and the business rules themselves are unchanged.

- **Schema errors are always reported.** When the XML does not match its schema (XSD), every rule set now reports it as an `XSD` finding with its line and element. With `France CTC`, a CII invoice that failed only the French schema used to look clean.
- **"rules not run".** After a schema error, the business rules of that rule set are not checked. The result now says `rules not run`, so a short list of findings is not mistaken for the whole story. Correct the `XSD` errors and validate again.
- **More about each party.** `Overview` shows the seller's and the buyer's name, VAT ID (or tax number), country and Peppol participant ID. Hover over a label for its business term.
- **Right-click in the XML.** Select a value and right-click for `Copy`, `Paste` and a Peppol lookup. A value with a four-digit `schemeID` on its line is looked up live; other text searches the Peppol Directory. Nothing is sent before you choose the command.
- **A flat Christmas theme and a deeper XML in Light.** Christmas has no gradients any more and keeps its colours. In Light, the XML editor is a little darker than the card around it.

---

# Peppol-utils 2.3.1 release notes

Peppol-utils 2.3.1 makes the window smoother and quicker to respond. Validation rules, conversion, saving and Peppol lookups are unchanged.

- **Scrolling glides.** One notch of the mouse wheel moves every page, list and XML view smoothly, as in a browser. On Windows with a display scale above 100%, the wheel used to move less than it should.
- **Nothing jumps on `New test invoice`.** Switching between `Invoice` and `Credit note`, choosing another country or typing a wrong amount no longer moves the other fields.
- **Typing in a large XML is faster.** In a 700 KB invoice, the window could stop for up to 0.4 seconds at a key. Now it is usually a few hundredths of a second, with an occasional pause of about 0.1 seconds.
- **Fewer pauses while you work.** The app frees memory when you pause or work in another app, not two seconds after it opened or checked an invoice.
- **Calmer pages.** Panels and pages fade in briefly, and short tasks no longer flash a grey cover. With animations turned off in Windows, nothing moves.
- **PDF pages keep their place.** A page stays visible while you zoom, and a PDF tab comes back where you left it.
- **A plain line above the findings.** In Light and Christmas, the Validation line has no pale red, yellow or green background any more. The badge shows the result, as in Dark and Dimmed.
- **Open while the app starts.** `Open invoice` works at once; the file opens as soon as the invoice engine is ready.

---

# Peppol-utils 2.3.0 release notes

Peppol-utils 2.3.0 makes test invoices and Factur-X PDFs, has a new start screen and can check for updates. Saving and Peppol lookups are unchanged.

- **Make a test invoice (beta).** `File` > `New test invoice (beta)` (`Ctrl+N`) makes an invoice or a credit note for Belgium, France, Germany, Italy, Poland, Spain or the United Kingdom. Choose the format, the process (BT-23), the lines, discounts and charges; the file is saved, opened and validated. The companies are fictional. The form makes basic invoices only and is still being developed: add more by editing the XML by hand.
- **Convert to a Factur-X PDF.** `Convert` > `To Factur-X PDF` makes a Factur-X PDF from a CII or UBL invoice. The pages are those of `Visualize from XML`. When the PDF has to name another specification than the invoice, such as EN 16931 for Peppol BIS, the app says so. UBL invoices with sub-lines, lines that refer to other invoice lines or to an earlier invoice, prepaid payment details, or references to several earlier invoices are refused, because that content would be lost.
- **Conversions say what they leave out.** `UBL to CII` and `CII to UBL` now compare both documents and list the values that are missing, such as sub-lines or a second earlier invoice. Before, they were left out without a word.
- **A start screen that shows what the app can do.** It lists the commands that need no invoice, your last three files and what you can do once an invoice is open. The list of files stays on your computer, and you can clear it.
- **Check for updates.** `About` > `Check for updates` asks GitHub for the newest release and can open the download page, or the Store page. The app never checks by itself. The guide describes the request.
- **Thick outlines only for the keyboard.** A command run from the command palette no longer leaves a thick outline around a button.
- **Newer rules and libraries.** Flux 1 and Flux 10 documents are checked with the 1.2 rules of the French portal; 1.1 can still be chosen in `Select version`. `phive-rules` moves to 5.1.1, phive to 13.0.2, peppol-commons to 13.4.1, ph-commons to 12.9.1 and ph-schematron to 11.2.0, which also brings the phoxtrot 0.6.0 stylesheet processor. The other rule sets give the same results as before.

---

# Peppol-utils 2.2.3 release notes

Peppol-utils 2.2.3 makes text easier to read and tidies the window. Validation rules, conversion and saving are unchanged.

- **Smoother text on Windows.** Letters are smoothed in both directions. Before, enlarged XML could show broken strokes.
- **Softer XML colours in Light.** The gold of the tags is less bright.
- **Clearer menus.** `File`, `Tools` and `About` are larger and a little thicker. The title bar starts with them, without the logo, and the search is in the middle of the window.
- **Matching buttons.** `Convert` and `Validate` have the same width, and a thin line sets their arrows apart.
- **A straight code lists page.** On `Tools` > `Peppol code lists`, the table ends where the search above it ends, until you drag the gap beside it.
- **No line while resizing.** The gaps beside the Peppol lookup and above the Validation drawer no longer show a blue line under the mouse. The pointer still changes where you can drag.
- **Menus where a Mac has them.** On macOS, `File`, `Tools` and `About` are in the menu bar at the top of the screen, and the window buttons line up with the title bar.

---

# Peppol-utils 2.2.2 release notes

Peppol-utils 2.2.2 fixes finding cards that could not be read near the end of the XML, steadies the code lists page and refines the look. Validation rules, conversion and saving are unchanged.

- **Errors near the end of the XML can be read.** The card that explains an error or a warning on one of the last lines was cut off, and the editor could not scroll further. It now comes into view whole, and a card taller than the editor can be scrolled to its end.
- **A search that stays in place.** On `Tools` > `Peppol code lists`, the search field has the same place and width in every list. `Ctrl+Tab` puts the cursor in the next list's search; it used to jump to the Peppol search in the title bar.
- **Whole identifiers.** The last line of a long identifier on the code lists page is no longer cut.
- **A neater logo.** The corners of the fold are rounded like the other corners of the sheet.
- **Slimmer scroll bars.** They are drawn half as wide and are as easy to catch as before.
- **Thinner highlights.** A clicked field or list gets a thin outline instead of a thick one. Keyboard focus keeps its ring.
- **One colour for Validate.** `Validate your invoice` in the Validation drawer has the colour of the `Validate` button above it, in every theme.

---

# Peppol-utils 2.2.1 release notes

Peppol-utils 2.2.1 refines the look of 2.2.0 and makes the panels easy to resize. Validation rules, conversion and saving are unchanged.

- **A softer Document card in Light.** `XML`, `Original PDF` and `Visualize from XML` sit on slate blue instead of black. The XML has gold tags, and the card that explains an error or a warning is light, so it stands out.
- **Larger XML text that is remembered.** The XML editor's text is 14px instead of 13px on lines of the same height, so as many lines fit as before. The size you choose with `−` and `+` applies to every XML tab and is kept the next time you open the app; larger sizes no longer spread the lines apart.
- **Stronger buttons in Light.** `Validate` is gold, `Convert` brick red and `Open invoice` on the start screen blue.
- **Clearer badges.** `Failed`, `Passed`, `Active`, `Missing` and the other state badges are outlines in the colour of their state, in every theme.
- **Panels resize where you expect it.** The resize pointer now appears in the whole gap above the Validation drawer and beside the Peppol lookup, with a line and a grip. Before, the first gap could not be caught at all and the second was one pixel wide.
- **No box around what you point at.** The validation line, file tabs, copy buttons and links no longer get a rectangle under the mouse, nor do the menus after a keyboard shortcut. Keyboard focus keeps its ring.

---

# Peppol-utils 2.2.0 release notes

Peppol-utils 2.2.0 adds a command palette and collapsible XML elements, puts the theme menu in the title bar, shows documents on a dark ground in Light and fixes validation results that could stay out of sight. Validation rules, conversion and saving are unchanged.

- **Command palette.** `Ctrl+Shift+P` (or `Tools` > `Command palette`) opens one field that finds and runs every command: type a few letters (`val`, `ubl`, `dark`), choose with the arrows and press Enter. Shortcuts are shown beside their commands, the commands you used last come first, and a command that cannot run now says why. `#` searches the bundled Peppol code lists offline (`#0225`), and `@` looks up a participant ID or searches the Peppol Directory (`@0225:123456789`, `@company name`); nothing is sent until you press Enter.
- **Collapse and expand XML elements.** A chevron beside the line number hides the lines inside an element, a long start tag or a comment, as in VS Code, and `⋯` marks the collapsed line. `Ctrl+Shift+[` and `Ctrl+Shift+]` do the same at the caret, and the command palette also has `Collapse all elements` and `Expand all elements`. It only changes what you see: saving, copying and validating use the whole XML, and Find or a finding inside a collapsed element opens it. An element of more than 3,000 lines stays open.
- **Documents on a dark ground in Light.** In the Light theme, `XML`, `Original PDF` and `Visualize from XML` now sit in a dark card; every other panel stays light and the pages stay white.
- **The Peppol search field stays.** The search field in the title bar no longer disappears while the Peppol lookup is open. It and the panel's field show the same text.
- **A title bar in the logo's colours.** In Light and Dark, the title bar has the blue of the logo, the menus have its gold, and the logo itself is drawn in gold lines on the bar instead of sinking into it.
- **A status bar that balances the title bar.** The status bar is taller, with larger text, and the text is white in Dimmed.
- **Its own name and icon on macOS.** The app started from the JAR is now `Peppol-utils` in the menu bar and has its logo in the Dock, instead of `java` and the icon of a command-line program. On macOS, the JAR now runs only on Apple Silicon, with an ARM64 build of Java; the libraries for Intel Macs are no longer in it.
- **The theme switch is easy to find.** A button at the right end of the title bar, beside the window buttons, shows the current theme (sun, moon, half-filled circle or tree) and opens a menu of Light, Dark, Dimmed and Christmas. It replaces the button in the bottom-right corner, which cycled through the themes. The title bar, `Tools` > `Appearance` and the command palette share the selection.
- **Dimmed, a fourth theme.** A charcoal workbench with a grey title bar and the XML colours of Monokai Dimmed.
- **Validation results always come into view.** After a run, the Validation drawer could open with no height, hidden behind the status bar, so only the status line told the result.
- **The status bar forgets a repaired error.** After a slip in the XML editor is corrected, the status bar says that the XML is well-formed again instead of still calling it broken.
- **Clearer state badges.** `Failed`, `Passed`, `Active`, `Deprecated`, `Missing` and the other states are now a coloured word on a neutral badge with a grey edge, in every theme.
- **A shorter Validation header.** The open drawer no longer repeats the rule set that its `Select version` list already names, so the verdict and the counts have room. Point at the verdict to see the rule set and the time.

---

# Peppol-utils 2.1.1 release notes

Peppol-utils 2.1.1 makes the window act on what it shows, fixes conversion and command-line defects found in a double code and UI review, and improves keyboard and contrast accessibility. Validation rules are unchanged.

- **Every tab is its own document.** `Validate`, `Save`, `Save as` (`Ctrl+S`, `Ctrl+Shift+S`), `Convert` and `Visualize from XML` act on the selected tab: your invoice, or a converted or generated result tab, which used to be ignored in favour of the invoice. Each tab keeps its own validation result and gets it back when you return to it; any edit marks it out of date, and the drawer says so once, with the first reason. On a result tab, a finding takes you to its XML location. Finding cards and ghost lines belong to the original invoice tab. The first `Ctrl+S` asks for a destination. Later saves write to the last destination and keep the result’s validation report. `Save as` always asks. Both protect the original invoice and other open files. `Visualize from XML` draws the edited XML again after a change.
- **Undo stays with its invoice.** After you close an invoice or open another, `Ctrl+Z` in the XML editor can no longer bring back the previous invoice's XML.
- **The Peppol lookup follows the invoice.** An open lookup re-judges its "This invoice" and document-type lines when another invoice is opened or closed, or when an edit changes the document type or process. An invoice whose Seller or Buyer `EndpointID` is empty but has a `schemeID` opens again; the party shows that its address is missing, so you can fill it in.
- **Conversion keeps a zero VAT total.** UBL to CII used to drop the invoice total VAT amount (BT-110) when it was zero, as on an exempt or reverse-charge invoice; it is now kept, in the invoice currency.
- **Command line on Windows.** When the code page loses characters of a path, an output name that only resembles an existing file (`ref.xml` and `réf.xml`) is refused instead of replacing that file, and a long name of non-ASCII letters no longer makes the matcher take exponential time.
- **PDF preview memory.** Large scanned images in a PDF are decoded at about the preview's resolution, and on the JVM an out-of-memory error while drawing a page is shown as a failed page instead of escaping. The native window still ends if its heap runs out (GraalVM fixes that option when the image is built).
- **One title bar.** Where the platform supports an extended window, the title bar holds the app icon, the menus, the Peppol search and the system window buttons. The button in the bottom-right corner shows the current theme and cycles through Light, Dark and Christmas; under Windows High Contrast it reads `High Contrast` and rests. The title bar is 36 px high and the status bar 24 px (Christmas 32 px, for its lights), whatever the window state: on a 125 % display the title bar could change height between maximized and restored.
- **Keyboard and contrast.** The current menu item is filled with the accent colour (it used to be a faint wash, the same as hover), and the menu bar shows a focus ring after `Alt`, `F10` or `F6`. On `Peppol code lists`, `Ctrl+Tab` moves between the lists, `Ctrl+F` goes to the search box and the table shows keyboard focus. Light's XML namespace prefixes and punctuation are darker (about 4.9:1), scroll thumbs reach 3:1 in every theme, and Dark's disabled toolbar buttons fade so they no longer look enabled. Hovering over the Validation drawer arrow highlights its background, and Print Screen and Windows+Shift+S keep the keyboard focus indicator as it was.
- **A quieter lookup mark.** The Seller or Buyer section whose lookup is open is a faint tone without a ring, in every theme.
- **Wording.** The guides name the Peppol Directory search beside the lookup as the only network access.
- **Build scripts.** The protected-JAR smoke test no longer accepts a desktop that crashed with a message mentioning Glass or the toolkit, and the worker metadata regeneration traces the network scenarios by default.

---

# Peppol-utils 2.1.0 release notes

Peppol-utils 2.1.0 updates the bundled Peppol code lists, adds a Christmas theme and polishes a few details of the window. Nothing changes in validation, conversion or saving.

- **Peppol code lists v9.8.** `Tools` > `Peppol code lists` shows the OpenPeppol eDEC Code Lists v9.8 (released 2026-11-26) instead of v9.7, still bundled and offline: Document types (351), Participant identifier schemes (106), Processes (126), Transport profiles (5) and SPIS use cases (2). New document types include the Iceland Augmented Card Transaction invoice and credit note, TW PINT 1.0 and the eTendering 1.2 and 1.3 messages. Among the schemes, `TW:UBN` (Taiwan Unified Business Number) is new (code `9960` in the published data, which the OpenPeppol change log lists as `9966`), `0193` UBLBE is now removed, the `0225` FR:CTC pattern accepts a dot, and `0106` NL:KVK, `0240` LU:MAT and `9944` NL:VAT were updated.
- **Christmas theme.** `Tools` > `Appearance` > `Christmas` is a festive version of the Light theme: a cranberry top bar with frosted pines, gold bells and Santa's sleigh, pine-green accents on a warm snow-white ground, gold `Validate` and `Open invoice`, a string of lights over the status bar, a holly sprig by `Overview`, and a winter scene with a snowman on the start screen. Snow falls in the top bar and on the start screen (`Falling snow` turns it off); it moves only when Windows' animation effects are on and pauses while the window is minimized or in the background. Error, warning and success colours are unchanged, and Dark and Windows High Contrast never show the decorations.
- **A quieter mark under a finding.** The element under a selected finding in the XML editor is now marked with a row of small dots instead of a wavy line; the light band over the line and the finding card are unchanged.
- **Dialogs keep their whole text at 125 % and 150 % display scaling.** The `Unsaved changes` question and other confirmations no longer cut off their last line on a laptop screen scaled above 100 %.
- **Smaller fixes.** The XML editor's disabled `Save` no longer shows a box around it, and the search fields of `Peppol code lists` and `About` now look like the Peppol lookup's field, with the same thin focus ring.

---

# Peppol-utils 2.0.0 release notes

Peppol-utils 2.0.0 adds Peppol Directory search to the Peppol lookup. Nothing changes in validation, conversion or saving.

- **One field for every Peppol question.** The top bar's field is now `Search Peppol: name, VAT or participant ID…` (`Ctrl+L`), and the lookup panel's field takes the same input. A participant ID such as `0225:123456789` (with or without `iso6523-actorid-upis::`) is looked up live on Production and Test, as before. Any other text searches the Peppol Directory; the panel's button reads `Search` or `Look up` accordingly.
- **Directory search.** Production searches directory.peppol.eu and Test searches test-directory.peppol.eu, at once. Each environment tile shows its result count. Each result shows the country, the published name, the participant ID, a `Billing invoice` pill when the participant lists a Peppol BIS Billing invoice or credit note (or a `No Billing invoice listed` pill), and how many document types it lists, with a button that copies the participant ID. `Show 20 more` loads the next page; the Directory serves the first 1,000 results of a search.
- **Filters.** `All countries` and `Receives invoices` (participants that list the Peppol BIS Billing 3.0 UBL invoice) narrow the search; changing one runs the search on the screen again with the same text. Text typed or put in the field since (a party's name, an unfinished edit) is never sent that way; it waits for Enter or Search. A change made while a search runs applies when it ends.
- **Directory data says what it is.** A line above the results reads “From the Peppol Directory, which can lag behind the SMP. Open a result or search an exact participant ID for live data.” The status bar ends with “(Directory data, not checked live)”. A direct participant ID lookup shows no such note: it is live.
- **From a result to live data.** A click on a result looks its participant up live on both Production and Test, like any lookup, and shows the environment the result came from first, and `‹ Directory results for …` goes back to the list without searching again.
- **No answer is not "no participant".** A Directory that cannot be reached says so (“This says nothing about whether a participant is registered”), a Directory that asks to wait (HTTP 429) says when to search again, and no match explains that not every participant publishes to the Directory and offers to search again with one filter fewer (all countries, then without the invoice filter). An answer that lists a result without a participant ID, answers another page than the one asked for, or counts results it does not list, is a failed search, not an empty one.
- **Suggestions.** A participant ID registered on neither network offers `Search the Peppol Directory for <value>`, which can find the participant under another identifier scheme. A Seller or Buyer whose Endpoint ID is not a usable participant ID offers `Search Directory` instead of a disabled `Peppol lookup`: it puts the party's name in the field, and nothing is sent until you press Search.
- **A lighter lookup panel.** The panel separates by surfaces instead of outlines: the field is a tonal pill that turns white with a thin focus edge while you type, the two filters are chips (`Receives invoices` fills dark with a check mark while it is on), Production and Test above Directory results form one segmented control, and the results have no rules between them, only a rounded tint under the pointer. A participant's Document types list looks the same: no rules between rows, a rounded tint under the pointer, and an open type and its details in one rounded wash. The selected Production or Test tile of a lookup is a raised white face with a hairline instead of a dark ring, and the note over Directory results is a small italic aside. Dark keeps a quiet edge on these controls and High Contrast a full one. The top bar's search field shows a thin amber edge while it has focus, instead of a thick blue ring.
- **Copy says it copied.** A copy button in the lookup (a participant ID, an SMP or endpoint URL, a document identifier) turns into a check mark for a moment, and a note at the foot of the panel shows `Copied` with the value.
- **Privacy.** A Directory search sends only the typed text, the country and Billing invoice filters and the page, over HTTPS, to the two Directory hosts; nothing else from the open invoice. The shield at the end of the field, About and the user guide say so. Like a lookup, the search runs in the one-shot worker, so the window never loads the HTTP stack.
- **Safety.** The Directory's answer is read with the hardened XML parser (no DTD, no external entities), at most 4 MiB, and the whole exchange ends after 15 seconds, and every list and text in it is capped; redirects and retries are off. The search uses the JDK's DNS resolver, so it binds no wildcard UDP socket. Helger's `peppol-directory-searchclient` 1.0.2 (Apache-2.0) builds the query.

---

# Peppol-utils 1.9.15 release notes

Peppol-utils 1.9.15 fixes the Peppol lookup of the Microsoft Store app and polishes how that app fits into Windows. Nothing changes in validation, conversion or saving.

- **Peppol lookup in the Store app.** On some PCs (seen on Windows build 26300), every Peppol lookup of the Microsoft Store app failed at once with `DNS technical failure … (TRY_AGAIN): network error`, before anything was sent; the installer, the JAR and the same program copied elsewhere worked. The lookup's DNS client wakes itself through a local socket that Java creates in the temporary folder below AppData, and Windows virtualizes AppData for an app installed from the Store, where connecting to that socket failed. The worker now keeps that socket in its own jobs folder (`%USERPROFILE%\.peppol-utils\worker-jobs`), outside AppData. Nothing else is sent or stored differently.
- **A clean icon.** The Store app's icon on the taskbar, in Start's app list and under Open with no longer sits on a square of the Windows accent colour: the package now carries the "unplated" logo sizes Windows looks for.
- **Open with.** The Store app is listed under Open with for `.pdf` and `.xml` files. It does not become the default app.
- **About.** `What this app does` lists today's features; `How it was made` credits OpenAI Codex and Claude Code as development tools; `Quick start` mentions the Tools menu and links the release page instead of a guide that is not shipped; `Privacy and network use` says what a lookup sends (the participant ID, and the revocation-list downloads over plain HTTP); `Built with` adds veraPDF, en16931-cii2ubl, ph-redact and the OpenPeppol code lists v9.7.

---

# Peppol-utils 1.9.14 release notes

Peppol-utils 1.9.14 sharpens the zones of the main window and gives the Dark theme a new palette. Nothing changes in validation, conversion or saving.

- **Outlined sheets.** The Document card, the Validation drawer and the Peppol lookup have a 1px grey outline, drawn over their content so that no edge is lost, so the three white sheets read apart from each other and from the pale ground. The Overview keeps no card.
- **Tighter gaps.** The gaps between the Overview, the Document card, the Validation drawer and the Peppol lookup are 8px instead of 12px, which gives a laptop screen back some room. The status bar text lines up with them.
- **A plain Peppol query.** The lookup's title, identifier field, shield and `Look up` button sit on the panel's own background; the grey rounded box behind them is gone.
- **One Dark Pro.** Dark replaces the Monokai Pro palette with One Dark Pro: grey-blue surfaces, brighter text and One Dark's own XML colours (red tags and prefixes, orange attribute names, green values, grey comments). Those syntax colours keep at least 3:1 against the editor, below the usual 4.5:1 for small text. All other text keeps 4.5:1. Buttons with a label have a clearer outline. The Peppol lookup's `Look up` button, the selected environment and the ring round the Seller or Buyer being looked up are One Dark blue. The top bar is unchanged.
- **No cut-off ring.** When the Overview is at its narrowest (for example a 14-inch Full HD laptop at 150%), the Seller or Buyer whose lookup is open no longer has the right edge of its ring cut off: the section title gives up some of its spare width instead.
- **The drawer's right edge beside the lookup.** With the lookup open as the third column, the Validation drawer's outline keeps its right edge.

---

# Peppol-utils 1.9.13 release notes

Peppol-utils 1.9.13 gives the four zones of the main window (Overview, Document, Validation and Peppol lookup) their own look, by surface rather than lines, in the spirit of a calendar app's sidebar, sheet and side panel. The layout and the information stay as they were. Nothing changes in validation, conversion or saving.

- **A pale ground.** The window's background is a pale blue-grey instead of grey. The document row lies on it with no line under it, and the profile badge is a soft chip without an outline. `Convert` and `Validate` have slightly rounder corners.
- **The Overview has no card.** It sits on the ground like a sidebar. While a party's lookup is open, that Seller or Buyer section is a soft tonal box (no ring) and its `Peppol lookup` button a deeper tone.
- **White sheets.** The Document card, the Validation drawer and the Peppol lookup are white sheets with 16px corners. The finding card over the XML has 12px corners, no outline and a softer shadow.
- **The verdict colours the drawer's header.** The validation line is tinted light red when the run failed, light yellow with warnings and light green when it passed (white when not run or out of date), with a round pill in a deeper tone of the same colour. The count chips are round, and the selected finding row is a light blue.
- **A calmer Peppol lookup.** The query (title, identifier field and `Look up`) is one soft rounded box; Production and Test are tonal tiles, the selected one white with a graphite ring. The title has no magnifier any more (the `Look up` button keeps its own), and `Close` is an X icon (its tooltip and screen-reader name stay `Close Peppol lookup`).
- **The privacy note is a shield.** The line under the field ("Only the participant ID is sent…") became a shield icon at the end of the identifier field. Point at it, click it or tab to it: its note says that only the participant ID is sent, that the lookup queries Production and Test, and that checking the registry certificates downloads revocation lists over plain HTTP. A screen reader reads the same text.
- **Dark and High Contrast.** Dark keeps its edges and a plain drawer header and takes the new shapes; High Contrast keeps every outline, now also under the lookup's query box.

---

# Peppol-utils 1.9.12 release notes

Peppol-utils 1.9.12 is a layout and polish release for the Peppol lookup and the window around it. Nothing changes in validation, conversion or saving.

- **The Peppol lookup no longer jumps.** Opening a document type that made the results taller than the panel used to bring in a scroll bar, which narrowed the results and moved every line. The bar's room is now always kept, and the bar shows only when there is something to scroll.
- **The lookup is a card.** Beside the Overview and the Document card, the lookup is a white card with rounded corners on the window's grey canvas, with the same 12px gaps. Its header has a little more room and a hairline under it.
- **One result line.** `Results for …` and the separate `Checked …` sentence became one line: the identifier, then `· checked 15:25 in Production and Test`. The `Look up` button's tooltip says that results are never cached, and the button now has a magnifier icon like the other buttons.
- **Calmer signals.** `Not registered` on a network is shown in grey with a circle-and-bar mark instead of a warning triangle: it is an answer, not a problem. The count badges on `Business Card` and `Document types` look the same whether the tab is selected or not. A document type with one process no longer says `1 process`; the count appears from two processes.
- **A quiet Close.** `Close` on the Peppol lookup, `About` and `Peppol code lists` is a neutral outline button instead of a red one, in Light, Dark and High Contrast.
- **The validation line carries its counts.** The verdict reads `Passed with warnings · 5 warnings` or `Failed · 2 errors · 1 warning`; the separate count marks after it are gone. When the line is short of room, the rule set and time end in `…`, and the line's tooltip shows all of it.
- **Columns that keep their proportions.** The Overview takes 18.75% of the window beside the lookup (22% without it) and the lookup 31.25% by default, at every window size: a 4K or 100% screen looks like a 1920px screen at 125%, instead of capping the Overview at 320px. The Overview's label column is narrower and its sections are a little tighter, so more of it fits without scrolling.
- **XML lines are 20px tall.** The XML editor's lines were 15px (Cascadia Mono) or 17px (Consolas) at 13px text, because the editor's own stylesheet overrode the line padding. They are now 20px with either font, as designed.
- **Slimmer bars.** The document row and the status bar are a little shorter, and the status text is darker for easier reading.
- **Endpoint ID.** The Overview's Seller and Buyer rows label the electronic address `Endpoint ID`, the Peppol name of its element, so the label fits on one line; its tooltip names the EN 16931 term (`Seller electronic address (BT-34)`, `Buyer electronic address (BT-49)`). The notes under a party that explain why its lookup is not available say `Endpoint ID` too. The visualized invoice keeps `Electronic address`.
- **Rows that fit their text.** An Overview value that just fits on one line no longer leaves a blank line under it, and after Maximize a value that had wrapped in the smaller window (a scheme name, the guideline) no longer keeps the blank lines of its wrapped height.
- **The validation drawer is a card.** Collapsed or open, the validation line and its findings sit on a white card with rounded corners, with the same 12px gaps as the Overview, Document and lookup cards: it starts under the Overview and ends under the Document card, and beside the lookup it ends level with the lookup card.
- **Save on the XML toolbar.** The `XML` tab has a `Save` button before `Pretty print`. It does what `File > Save changes` and `Ctrl+S` do, and it is enabled only while there are unsaved changes.
- **Calmer dialogs.** In every confirmation dialog the icon sits level with the question, and the text under it starts under the question's first letter. The save dialog no longer repeats the file's path, which the document row already shows. The button that Enter chooses no longer wears a focus ring before you use the keyboard: a filled one is marked by its fill, a plain one by a thin blue outline.
- **No grey strip under the pages.** The PDF and the visualized invoice no longer show a thin strip of the grey backdrop along the card's bottom edge.

---

# Peppol-utils 1.9.11 release notes

Peppol-utils 1.9.11 fixes a crash of the Windows app in `Tools > Peppol code lists` and names the country next to its code.

- **Crash fixed.** Selecting participant identifier scheme 0246 (German `DE:GEBA`) closed the Windows app. Its text holds an accented letter written as a base letter plus a combining mark, which Windows lays out through DirectWrite, and the native window had no registration for that call. The universal jar was not affected. The native window now also registers the other window classes that Windows calls back into, which fixes screen readers and other UI Automation clients that read the text of a text field.
- **Country names.** The Country filter in the code lists reads `DE - Germany` (ISO 3166-1 names), the details card names the country, and searching for a country name finds its entries. Table cells keep the two-letter code.

---

# Peppol-utils 1.9.10 release notes

Peppol-utils 1.9.10 ships the license files with the app and fixes three small things in the window.

- **License files.** This historical version introduced a license page in Setup and bundled the applicable terms and third-party notices with the app.
- **PDF pages are centred in the Document card.** The scroll bar's lane was kept only while the bar showed, so a page sat left of the card's centre.
- **No hand cursor on the open tab.** The selected document tab, including a lone file tab, shows the normal cursor and no hover wash.
- **One red Close button.** `About`, `Peppol code lists` and the Peppol lookup use the same bright red `Close` with a white label, with matching colours for Light, Dark and High Contrast.

---

# Peppol-utils 1.9.9 release notes

Peppol-utils 1.9.9 adds an optional Dark theme and Replace in the XML editor, and fixes copy and paste in the XML editor, a Technical details outline that stayed after a click, and the Validation panel after a save.

- **Optional Dark theme.** Choose `Tools > Appearance > Dark` or `Light`, or use the sun or moon button at the right end of the top bar. The window changes immediately and the app remembers the choice. PDF pages and `Visualize from XML` keep their white paper, and Windows High Contrast still takes precedence while it is on. The Dark palette is measured for contrast; the Peppol lookup panel and the highlighted Seller or Buyer use the same Monokai surfaces as the rest of the window.
- **Replace in the XML editor.** `Ctrl+H`, the arrow left of the search field or `More XML tools` > `Replace in XML` adds a Replace field. `Replace` changes the selected match and moves to the next (the first press only selects it); `Replace all` changes every match in one undo step. The controls are off while the XML is read-only. The find bar floats over the top right corner of the editor, as a card, instead of pushing the text down.
- **Copy, cut and paste work again in the XML editor.** The editor now puts plain text on the clipboard and reads plain text from it, instead of a private clipboard format (`AccessibleCodeArea`).
- **No outline left on Technical details.** The finding card's `Technical details`, `Copy` and `More` buttons showed their keyboard ring after a mouse click; the ring now appears only for keyboard use.
- **The Peppol code lists' search ring is not cut off** at the left edge of the page.
- **Save asks one question.** The dialog offers `Save changes` (the filled, Enter default button) and `Cancel`; a copy is `File > Save as`, which the dialog now says.
- **The Validation panel stays usable after a save.** It shows the result of the save's check with the time it ran, and its findings still lead to their lines in the XML (before, a click did nothing and the time was the earlier run's).

---

# Peppol-utils 1.9.8 release notes

Peppol-utils 1.9.8 is a design-review release: a calmer layout, one icon family and the removal of a real company's identifier from examples.

- **Examples use a dummy participant.** The two Peppol identifier errors and the release notes use `0225:123456789`, never a real company's identifier.
- **The window title names the app.** It reads `Peppol-utils - Your local e-invoice workbench`; the document row below already shows the file name.
- **Amber menu labels.** `File`, `Tools` and `About` take a mid amber (`#fed875`) on the navy bar, 6.6:1 or more at rest and 5.1:1 or more on the hover wash.
- **Tooltips stay inside the window and wrap.** A tooltip that would cross the window's right edge slides left, and a long one wraps at 360px instead of running on in one line (`TooltipPlacement`).
- **Calmer layout.** Scrollbars show only while the pointer is over their area or focus is inside it; the cards, the Overview's section rules and the lookup panel's inner lines are gone (High Contrast draws them back); the gutter between the columns grows from 8 to 12px; a converted XML tab shows one quiet line instead of a two-line band.
- **One icon family.** Every icon is Material Symbols Outlined in three sizes (14, 16, 18px) and the Slate colour; `Save as` on a converted tab is a quiet text button like `Pretty print` and `Copy`; Buyer takes a building icon.
- **Calmer colour and borders.** `Validate` is a pale amber face with a soft edge instead of a solid fill; the finding card over the XML is a cool grey (`#e8edf5`) with a firm edge, a 4px severity bar on its left and a deeper shadow; `Select version` is no longer bold; a selected Production or Test card has a soft edge instead of a 2px dark one; the document row, drawer and context menu use the lighter hairline.
- **Lighter type.** Badges (`Active`, the profile, a code list's state), the status bar, `Unsaved`, the page and zoom readouts, field labels in the finding card, About's dependency names, code-list keys and error messages are regular weight instead of semibold or bold; the verdict pill is medium and the Production and Test labels semibold. Titles, tabs, the file name, buttons and the amount due keep their weight.
- **A calmer finding card.** Its type is two sizes (the header and the message, then everything under them), one bold (the code), Segoe UI throughout and two text colours; before, the message, the term, the tag, the breadcrumb and the technical values each had their own size, and the monospace rule for technical values never took effect.
- **One left edge.** The first menu label and the file icon start 12px in, level with the edge of the cards and the validation pill.
- **`Peppol lookup` in the Overview** is a text-only button in the link blue (`#175cd3`) with no outline in any state; its icon sits level with the values below. Peppol lookup results (`Not published by SMP`, `Process and endpoint unresolved`) are no longer bold.
- **Dialog buttons have no ellipsis.** The unsaved-changes dialogs offer `Save`, and the replace dialog `Save a copy`; only commands that open a file chooser from a menu or toolbar keep the `…`.

---

# Peppol-utils 1.9.7 release notes

Peppol-utils 1.9.7 is a maintenance release: one conversion fix, three performance fixes, a security and privacy hardening round and the removal of dead code.

- **CII to UBL keeps the identifiers of non-French invoices.** The conversion cleaned every converted UBL of party and delivery-location identifiers without a `schemeID` or with a repeated scheme, a clean-up that only the France CTC rules need, so any other invoice lost them without a word. The clean-up now runs only when the CII invoice is French: its guideline names France (the France CIUS, `extended-ctc-fr`, the Flux 1 profiles), a party is in France or has a French VAT number, or an identifier uses the scheme 0002, 0009 or 0225. A German invoice with a party identifier now keeps it through CII to UBL and back to CII; a French invoice is cleaned as before.
- **Opening a Factur-X PDF does less work.** The open inspected the PDF and extracted its XML, then the validation did both again. It now reuses what the open holds, which saves two of the worker's full loads of the PDF. The public `FacturxService` API is unchanged.
- **One XML parse per editor refresh.** The desktop parsed a standalone XML twice after each typing pause and on open, once for the analysis and once for the Peppol process identifier. `XmlInvoiceAnalysis` now carries the process identifier (an added component; the six-argument constructor stays).
- **Fast scrolling in a large PDF.** A page render that was still queued when its page left the visible range is skipped, so the page where you stop is drawn first instead of after every page you passed. Changing the zoom or the document cancels the renders it makes obsolete.
- **A huge compressed attachment can no longer exhaust memory.** A PDF whose embedded stream inflates to a very large size made the worker run out of memory (exit 3). Embedded streams are now decoded with a bound; the file is refused with a finding or a controlled failure and the peak memory stays near 72 MB.
- **Truthful Peppol lookup text.** The lookup page and the user guide state that the check of the SMP certificate downloads CRLs over plain HTTP from the hosts those certificates name (for example `c.pki.goog`); no invoice data is sent. https is not possible for CRLs, so revocation checking stays on.
- **Links open only over https.** The desktop opens an external link only when it is an absolute https URL.
- **Anonymized Factur-X in the private job folder.** The temporary copies made while anonymizing a Factur-X PDF now stay in the worker's private job directory, not beside the source file (which may sit in a synced folder). `FacturxService` gains an overload; the existing one is unchanged.
- **CLI errors stay JSON.** A usage error returns exit code 2 and a JSON error that names the registered rule-set versions when one is unknown; `validate` refuses a file that is neither `.pdf` nor `.xml`, `extract` refuses to overwrite its input PDF, and an unexpected `Error` (stack overflow, out of memory) prints a JSON error instead of a stack trace.
- **Native app renders an invoice with an XInclude element.** `Visualize from XML` ended with an internal error in the installed app (not the JAR) when a note carried an `xi:include` element. XInclude is still never processed; the message bundle the unknown element needs is now in the native image.
- **Maven wrapper checksum.** The wrapper distribution is verified by SHA-256.
- **Newer rule sets and libraries.** The Helger rule sets move to `phive-rules` 4.7.3, phive 12.3.2, peppol-commons 13.3.0 and ph-commons 12.8.0, with JAXB 4.0.9, ph-ubl 10.3.0 and httpcore5 5.5. Kaltblut moves to 1.0.0, and the Schematron group moves together: ph-schematron 11.0.0 on Saxon 13.1, xmlresolver 6.1.1, schxslt2 1.11.4, commonmark 0.33.0, ph-pdf-layout 8.4.4, ph-xsds 4.1.2 and ph-diver 4.4.0. JavaFX stays at 25.0.5.1. The native worker metadata was regenerated for them. Peppol BIS Billing 3.1.0 is now registered but valid only from 2027-02-22, so a Peppol invoice keeps validating with BIS Billing 3.0.22 and the newer version is selectable; the validation result states the default version and the desktop labels a chosen version as older or newer than it, not as older than the latest.
- **Dead code removed.** Unused methods, constants, icons, style classes (22 in `peppol-utils.css`), the unwired `ApplicationVersion` and the `--internal-worker`, `-worker` launcher and `PEPPOLUTILS_NATIVE_DIR` paths left from the jpackage layout are gone, together with the never-activated Maven `windows` profile; the duplicated PDF helpers of the core live in one package-private class. `PeppolService.evaluateCompatibility` is deprecated, not removed, and the `ValidationLayer` constants stay, because both are public API.
- **Build.** `tools/select-maven-jdk.cmd` is the single JDK selection of the native build and metadata scripts and refuses a GraalVM or non-25 JDK for Maven; the CI native jobs use the same GraalVM 25.0.5 build as the releases; the packaged-JAR test of the CLI reads the JAR name from the build.

---

# Peppol-utils 1.9.6 release notes

Peppol-utils 1.9.6 fixes the Peppol lookup of the Windows app.

- **Peppol lookup works on more participants in the Windows app.** A participant whose SMP gives its endpoints an activation date, for example `0225:123456789` on an SMP that publishes it, showed `Registered, but some Billing metadata could not be verified` in the installed app, with no endpoint, while the universal JAR showed its active Billing endpoint. The native worker could not create the JAXB date adapter that reads that date, because the traced SMPs never published one; every date and time adapter is now registered, and a test checks it.

# Peppol-utils 1.9.5 release notes

Peppol-utils 1.9.5 fixes a hang of the Windows app, lets you validate with an older version of the detected rules, saves anonymized copies of invoices and adds the Peppol code lists.

- **Save an anonymized copy.** `Tools` > `Save anonymized copy` writes a copy of the open invoice that can be shared, for example in a bug report. Party names, addresses, contacts, party, tax and endpoint identifiers, bank accounts, document numbers, references, notes and attachments are replaced; amounts, tax rates and categories, currencies, countries, dates, quantities, item names and the profile stay, and the VAT identifier keeps its country prefix (`FRANONYMIZED-TAX-ID`), so the copy validates like the original. A CII or UBL invoice is saved as XML. A Factur-X PDF is saved by default as a new Factur-X PDF whose page is drawn from the anonymized XML with the `Visualize from XML` layout: the original pages would still show the real names, so they are not kept. The copy goes to a file you choose and never replaces the open invoice. Before it writes, the app checks that no original name, address or identifier is left and refuses the copy otherwise (the message never names the values). The rules are the XSLT stylesheets of ph-redact 1.1.0 (Apache-2.0), run on Saxon. The core adds `FacturxService.anonymizeXml` and `anonymizeToFacturx`; the worker adds the operations `ANONYMIZE_XML` and `ANONYMIZE_TO_FACTURX` (protocol 3, unchanged).
- **Peppol code lists.** `Tools` > `Peppol code lists` opens the OpenPeppol eDEC Code Lists v9.7 (released 2026-07-02), bundled with the app, so it works offline: Document types (321), Participant identifier schemes (105), Processes (109), Transport profiles (5) and SPIS use cases (1). Each list has a search (every word must match; codes, names and identifiers are searched), a state filter (`Active`, `Deprecated`, `Removed`) and its own filters (category and community, country, scheme). Active entries come first; a header sorts the table. The details card shows the code with `Copy`, the full identifier, the state and what it means, and every published field; a document type links to its processes and a process lists the document types that use it. `Esc` clears the search, then closes the page.

- **Visualize from XML no longer hangs the Windows app.** With an invoice that has a bank account, `Visualize from XML` in the installed app (not the JAR) spun for ever, and neither `Cancel` nor closing the window ended it. The payment QR code is a 392-pixel image drawn small. PDFBox's default bicubic smoothing then calls `Image.getScaledInstance`, which starts the Windows AWT toolkit, and in the native window that start never returned. Pages are now drawn with bilinear smoothing, which never calls it. `Cancel` now also stops the preview after 3 seconds, and the native app always exits within 5 seconds of its window closing.
- **Older rule versions.** After an `Auto` run, the open validation drawer has a `Select version` list naming the rule set and version that ran, for example `EN 16931 CII 1.3.17 (latest)`, as a blue chip; it lists the registered versions newest first. Choose an older one to validate again with it, for a receiver whose access point has not installed the newest rules yet: the chip turns yellow, and the drawer line names the older rules; the next runs of that invoice keep that version until you choose the latest again. The `Auto` menu entry now says `The latest rules for the detected syntax and profile`. Changing the rule set or opening another invoice goes back to the newest. Only versions whose rules are in the app are listed: all Peppol and XRechnung versions, but not the superseded Factur-X, EN 16931 and France CTC versions that the app leaves out to stay small. `France CTC` always runs the newest rules. The CLI takes `validate <invoice> --rule-set-version <version>` and its JSON names the rule set and its versions under `ruleSet` (`name`, `version`, `versions`, `names`); the core adds `FacturxService` overloads with a `ruleSetVersion` and a `RuleSetVersions` record, and every report states the version it ran as an `INFO` finding `RULE-SET-VERSIONS`. The worker request carries the optional `ruleSetVersion` field (protocol 3, unchanged).
- **The drawer opens on a run.** After `Validate`, the validation drawer opens by itself, one line per finding up to five, so the result is not missed.
- **An easier drawer edge.** The drawer's top edge can be grabbed over 12 pixels instead of 1, shows a wider grip and turns blue under the mouse. The empty middle of the open drawer's header is a second grip: drag it up or down to resize the drawer.
- **A plain start screen.** With no invoice open, the work area is white from edge to edge, without the framed card.
- **Peppol lookup.** The `Test` card shows `Registered` or `Not registered` like the `Production` card; in a narrow column both put the state on a second line. The identifier, process and endpoint values in the document details are blue.
- **Invoices with Vietnamese or other non-Latin letters in their path open from Explorer.** Windows passes a program's command line through the system code page, which turns letters it lacks into look-alikes (`Đ` into `Ð`, `ơ` into `o`) or `?`; a double-click on such a file used to open an empty window without a word. The app now finds the file again from the other letters of its path, opens it when exactly one file fits, and otherwise says that the file was not found.
- **`Auto` and the France CTC CIUS check use the newest EN 16931 rules.** The `eu.cen.en16931:*:latest` alias was pinned to 1.3.16 although the app ships 1.3.17; it now resolves to the newest registered version like every other rule set.
- **No invoice copy is left behind.** `Cancel` after the grace period, or closing the window while a worker runs, could leave the worker's private copy of the invoice in `%USERPROFILE%\.peppol-utils\worker-jobs`. The clean-up now always waits for the worker to end, closing the window waits (up to five seconds) for that clean-up before the app exits, and each start deletes job folders older than an hour that a crash left there.
- **Screen readers name the filters.** The code lists' `State`, category, community and other filters and the drawer's validation-set filter now have their names in Windows UI Automation (a JavaFX combo box takes its name only from a linked label).
- **`Save anyway` no longer reports a written file as failed.** Saving XML that is not well-formed with `Save anyway` wrote the file but then showed `Save failed`, because the summary of the saved file could not be built. The app now keeps the saved XML in the editor with an empty summary and says that the saved file could not be parsed for the summary view. More generally, when an operation finished but the window could not show its result, the message now says so (`Display not refreshed`) instead of calling the operation failed.
- **`Save as` never writes over an open file.** Saving a converted XML or a `Visualize from XML` rendering to the path of the open invoice, or of another open output, is refused with a message; before, only the operating system's `Replace?` prompt stood in the way, and the window kept calling the replaced invoice `Saved`. Repair, the unsigned copy and the anonymized copy already refused it.
- **A failed save no longer breaks the PDF view.** A save over the open Factur-X PDF that failed (a signed PDF whose unsigned copy you declined, for example) left `Original PDF` unable to draw its pages; the unchanged PDF is now shown again.
- **Commands chosen while the app is busy say why nothing happened.** A save or another command chosen while an operation runs used to do nothing silently, and `Save` in the unsaved-changes dialog closed the dialog without saving. The status line now says to wait for the running operation, also for the keyboard shortcuts (`Ctrl+S`, `Ctrl+O`, `Ctrl+Shift+S`, `F5`), in the XML editor too.
- **A report with thousands of findings no longer stalls or closes the window.** On a large invoice with about 17,000 findings, the window stopped responding for minutes after validation, because it scanned the whole XML once per finding to find its line; it now indexes the XML once, and the result is shown seconds after the worker ends. Reading the window's findings list with UI Automation (a screen reader or another accessibility tool) made JavaFX build a row for every finding, and the Windows app ran out of memory and closed; a list of more than 200 findings now offers only its visible rows to UI Automation, and the keyboard reaches the others. Showing a finding of an invoice written on a single line also closed the Windows app: the wavy underline under the finding was drawn along the whole element, millions of pixels wide, and now only its visible part is.
- **The `Validate` tooltip is right about saving.** It said that the chosen rule set also checks a save; saving always checks with the `Auto` rules, as the guide says.
- **CLI.** The JSON output escapes every non-ASCII character (`\u00e9`), so names and paths survive any Windows console code page. A path argument whose letters the Windows ANSI code page replaced (Vietnamese, Polish or CJK names arrive with look-alikes or `?`) is found again, as the desktop already did for Explorer; an argument that can name more than one existing file is refused with `Ambiguous path` instead of guessed, so `save` never writes to the wrong invoice. `--version` prints the CLI version. `save` no longer validates the original invoice before saving; the edited XML is validated as before.
- **Core input limits.** `inspectPdf`, the hybrid identity check and the unsigned copy check the 100 MiB source limit before loading a PDF, and `saveXml` checks the 10 MiB XML limit and validates and writes one private copy of the bytes, like `overwriteXml`. When Kaltblut cannot extract the XML, the PDFBox fallback now skips an unrelated attachment over 10 MiB (a scan, an archive) instead of failing.

---

# Peppol-utils 1.9.4 release notes

Peppol-utils 1.9.4 redraws `Visualize from XML` with phlox in a compact one-page layout and runs only the latest France CTC rule set.

- **A new invoice rendering.** `Visualize from XML` uses phlox 0.6.1, which reads the UBL or CII XML into its EN 16931 model, with a layout of the app's own:
  - the seller and the invoice number side by side in a light blue band, with the issue date, due date, tax point and currency;
  - the buyer, the delivery and the references in one row;
  - one table row per invoice line, with item identifiers, line notes, period and line allowances or charges under the item name;
  - the document allowances and charges in one table;
  - the VAT breakdown and the payment details (with a payment QR code when the XML has a bank account) beside the totals and a dark `Amount due` bar;
  - the notes in small print at the end.

  Labels and country names are in English and dates read like `19 Aug 2025`. A typical French Factur-X invoice now fits on one page instead of three. Every EN 16931 business term the XML carries is still shown; a test fails the build if the layout leaves one out. The XML is read by the hardened parser and without XSD validation, so an invoice that is still being edited renders. Characters outside the Latin, Greek and Cyrillic scripts (Japanese or Arabic, for example) show as `?` (1.9.3 showed `#`).
- **Only the latest France CTC rules.** The `France CTC` rule set runs the detected EN 16931 rules and the latest France CTC release. The legacy France CTC 1.3.1 rules and their `FR CTC 1.3.1` set in the validation drawer are gone.
- **Auto and Peppol BIS.** `Auto` runs the rules the invoice declares, Peppol BIS Billing 3.0 and Flux 1/10 included. This was already the case; a test now guards it and the guide says so.
- **XML tab.** `Format XML` and `Copy XML` are quiet buttons with an icon and a word, `Pretty print` and `Copy`, like Find and the text size, followed by a hairline before Find.
- **Worker fix.** After a worker process ended, the app could end unrelated processes of the user's session when Windows had reused the worker's process ID. It now ends only processes that started with or after the worker and never itself or one of its parents.

---

# Peppol-utils 1.9.3 release notes

Peppol-utils 1.9.3 gives the invoice more room in the desktop window, above all on a 1920×1080 screen, and separates warnings from errors by colour. It changes the desktop window only; the core, the CLI and the validation rules are untouched.

- **More XML on screen.** `Format XML`, `Copy XML`, Find and the text size moved from their own row into the Document card's tab row; when the card narrows they fold into `More XML tools` (Find first, then the text size). The gaps between the cards and the document row are smaller. In a maximised 1920×1080 window with one finding open, the XML tab shows 47 lines instead of 35.
- **A drawer as tall as its findings.** The validation drawer opens at the height its findings need, from one line up to the former 240px; a passed result keeps its short height. The height is set when you open the drawer, so a new validation run does not resize it, and a height you drag is kept as before.
- **A roomier Peppol lookup.** The lookup column takes about a third of the window instead of 30%, its header is more compact, and the details are no longer framed twice, so the document-type names and the Overview values fit on their lines.
- **Warning colours.** Warnings use a yellow (text #a16207, icons #b98000) instead of the orange that was close to the error red. The finding card is tinted by severity: light red for an error, light yellow for a warning. A ghost line for a missing element, its scope bar and the `Missing` tag on the card and in the drawer are yellow when only warnings point there, and red as soon as an error does. The high-contrast theme is unchanged.

---

# Peppol-utils 1.9.2 release notes

Peppol-utils 1.9.2 fixes the names in the Peppol lookup's `Document types` list. Nothing else changes.

- **Official document-type names.** The list used to build its own names and to keep the official name only when it recognised no profile. A CIUS it did not know was folded into a broader name: every XRechnung version was shown as `UBL Invoice — EN 16931 · EN 16931 compliant`, and every PINT variant as `PINT Billing`, so 77 different document types of the Peppol code list shared a name with another one. A document type in the code list now shows its official name from peppol-commons, the one the Peppol Directory shows (for example `XRechnung UBL Invoice V3.0`, `Peppol BIS Billing UBL Invoice V3`, `France UBL Invoice CIUS`). Any other document type is named after its own last specification identifier, and its tooltip shows the full identifier.
- The registration states, the process counts and the `This invoice` tag were always computed from the full identifier and are unchanged.

---

# Peppol-utils 1.9.1 release notes

Peppol-utils 1.9.1 refines the desktop window: continuous PDF pages, one-row toolbars, About as a page, a white validation panel and a neutral grey Peppol lookup. It changes the desktop window only; the core, the CLI and the validation rules are untouched.

- **Continuous PDF pages.** `Original PDF` and `Visualize from XML` show every page in one scrolling column. Each page has a white sheet of its size from the start; only the pages in view and their neighbours are rendered, so a long PDF opens at once and uses little memory. The page label follows the scroll, and the arrows jump to the top of the previous or next page.
- **One-row toolbars.** The Document card's toolbar and the XML toolbar never wrap. When the card narrows, the controls fold into a quiet `⋯` menu a group at a time (the arrows, then the zoom or text size, then the label shortens to `4 / 12`); the PDF's `⋯` keeps the page and zoom state, the rendering's keeps `Render again` and `Save PDF as`. The XML toolbar's `Format XML` and `Copy XML` are outlined buttons, and Find and the text size fold into `More XML tools`.
- **Zoom.** The PDF and rendering zoom (`−`, percentage, `+`) and the XML text size share one place at the right of the Document tab row; the XML toolbar keeps `Format XML`, `Copy XML` and Find. Zooming a PDF above the column width now really enlarges the page, with a horizontal scroll bar (in 1.9.1-RC1 the page stayed clamped to the column, so zoom seemed to do nothing).
- **Start screen.** `No invoice open` sits in a white card like the invoice cards, with its text in the middle of the card instead of at the left edge of the window; `Look up a Peppol participant` is in the Peppol graphite.
- **About is a page.** `About Peppol-utils` opens under the top bar instead of a dialog: the app and its libraries side by side (tabs `About` and `Libraries` when narrow). `Close` or Esc returns to the invoice exactly as it was. It makes no network request.
- **Peppol lookup.** Production and Test are compact cards on one line. In `Document types`, each row has a fixed, right-aligned process-count column and a dot column, so counts and dots line up whatever the names are; a long name shortens with an ellipsis (the rest of the name first) instead of pushing the count past the row border, and each process of a type sits under its own hairline. The detail tabs hide their counts before they would shorten a name, the privacy note under the field is one line (`Nothing from the open invoice is sent.`, with the full text in its tooltip), and closing the lookup restores the status message it replaced.
- **Validation.** The validation panel is white like the content above it and is set apart only by hairlines, as in an editor's bottom panel: one grey line above the drawer and one under the table header, with no line between findings and no shaded header bands. The verdict is in the pill (colour, icon and word) instead of a coloured top edge. A hovered or selected finding takes a light grey wash. The finding card over the XML is a light grey card with a firmer grey edge (new `-app-finding-*` tokens), the same grey as the selected finding, so it never blends into the white editor. The Peppol lookup moves from warm stone to a neutral grey (graphite ink and the dark `Look up` button unchanged). The panel is tighter: 24px finding rows, a 34px drawer line, less side padding and a closer finding card. The drawer opens shorter (about 120px) for a `Passed` result and never takes more than 40% of the window height until you drag it, so at 640px wide the XML editor keeps about 20 lines instead of 2.

---

# Peppol-utils 1.9.0 release notes
Peppol-utils 1.9.0 redesigns the desktop window and moves the toolchain to JDK 25.0.5.1, GraalVM CE 25.0.5.0.3 and JavaFX 25.0.5.1.

- **Toolchain.** The release is built with Oracle JDK 25.0.5.1, which fixes the HotSpot Base64 decoder out-of-bounds write (CVE-2026-114938, "Java4Shell"), and GraalVM Community 25.0.5.0.3. JavaFX moves from 25.0.4 to 25.0.5.1. The Windows installer's `Peppol-utils.exe` is a GraalVM native image with no HotSpot in it. **Users of the universal JAR run it on their own Java, so they should update that JDK to 25.0.5.1 or newer.** The bundled libraries have no published advisory (OSV check of the 159 libraries listed in About).
- JavaFX 25.0.5 no longer deserializes objects from the clipboard or drag and drop by default. Peppol-utils only copies and pastes text, so nothing changes for users.
- The Production and Test options of the Peppol lookup are two equal cards. Each shows the environment in bold with its radio on the first line, and the registration mark with its short state (`Registered`, `Not registered`, `Lookup failed`, `Checking`, `Not checked`) on the second. 1.8.2 cut the text to `Pro…` and `Tes…` in a narrow lookup column. The whole card is the click target, the arrow keys still move between the radios, and the failure reason stays in the tooltip and the result body.
- The top bar has three plain-text menus, as in VS Code: `File` (`Open`, `Save changes`, `Save as`, `Close invoice`, `Exit`; Alt+F), `Tools` (`Peppol lookup`, Ctrl+L; Alt+T) and `About` (`About Peppol-utils`; Alt+A). They have no icon or border, and while one is open, moving over a neighbour opens it. The bar is slimmer and the lookup field sits in its middle, balancing the menus. Selected tabs carry a softer Steel underline, and a lone file tab has none (it read as an underlined file name). `Peppol lookup` was in `File` and opened the panel; it now does what Ctrl+L does (focus the bar's field, or the panel's field when the panel is open).
- The window has three columns under a document row, and the top Invoice/XML tabs are gone. The row shows the opened file (icon and name), its format badge (the Overview's `Profile` value, no longer in the top bar), `Saved` or `Unsaved`, and `Convert` and `Validate` at the right. Each generated output (Converted CII or UBL, France CTC Flow 1) is a tab in the row after the file, with a dot while unsaved and a `×` (Ctrl+W) that still asks before discarding unsaved edits; selecting one shows its own Overview and a Document card with `XML` and `Visualize from XML`. The Overview takes about 20-22% of the width (240-320px), the Document card the rest, and the Peppol lookup about 30% when open as a third column; under about 1100px the lookup takes the Document card's place as before.
- The Document card has its own tabs: `Original PDF` (a Factur-X file only), `XML` (with a dot while it has unsaved edits) and `Visualize from XML`. A standalone XML has no `Original PDF` tab and opens on `Visualize from XML`. The XML toolbar (`Format XML`, `Copy XML`, find, zoom) shows on the `XML` tab only, and the separate `Visualize` button is gone. Ctrl+Tab walks the documents and their tabs.
- In the Peppol lookup, the `SMP & AP`, `Business Card` and `Document types` tabs put each label above its value. The label is small, uppercase and grey; the value is regular weight, in the sans font, in a dark slate grey, across the full column width, with the scheme in smaller lighter text under it. The `Active` badge of a process sits on the `Process` label line at the right. The `Overview` tab keeps its two-column layout.
- The validation drawer is one table instead of a list and a detail pane: a header row (Code, Message, Element, Line) and one 28px line per finding, grouped under one header per set when a run has several sets (no group header or set tag for one set). The Element column, with a dashed `Missing` tag for an absent element, goes when the drawer is narrower than about 1000px. The drawer opens about 240px tall at 1290×820 and keeps a height the user dragged to. The detail pane, its `Show in XML` button and its `Technical details` pane are gone.
- Selecting a finding that has a place in the XML (click, Up/Down, Home/End, F8, Shift+F8) switches the Document card to its `XML` tab, scrolls the line to about a quarter of the editor's height, marks it (light red band, wavy underline) and opens a **finding card** under it (under the ghost line for a missing element): the full message, the element with its `Missing` tag and breadcrumb, `Expected / allowed values` when given, `‹ n / N ›` and `×`, and a collapsed `Technical details` (validator test, layer, rule artefact, context, source document, validator flag or role) with Copy. The card is an overlay above the editor, never part of the text, undo, Save or Copy XML; it closes on Esc (focus returns to the table row), `×`, a switch of Document tab by the user, an edit at or above its line, or a new validation run. A finding with no place in the XML (for example a PDF container finding) expands under its row with the same card and a "No place in the XML" note; `could not run` keeps its cause and technical details in that form. In an out-of-date report the card opens with a note that the element may have moved.

---

# Peppol-utils 1.8.2 release notes

Peppol-utils 1.8.2 refreshes the desktop window: a `File` menu, a redesigned validation drawer, a new XML editor palette, and ghost lines for missing business terms.

- The top bar's `Menu` button is now `File` (Alt+F), with a document icon. Its items do not change.
- The XML editor uses a new colour palette (element names blue, namespace prefixes such as `ram:` a quieter blue, attribute names violet, attribute values teal, punctuation and processing instructions grey, comments grey italic) and Cascadia Mono 13px with 20px lines, or Consolas when Cascadia Mono is not installed. The text-size stepper still goes from 75 % to 200 %, relative to the new 100 %.
- The validation drawer is redesigned. Its line is 40px with a verdict-coloured top edge and a pill (`Failed`, `Passed with warnings`, `Passed`, `Out of date`, `Not validated`, `Could not run`). Open, it carries count chips that filter the findings (`All`, errors, warnings), the `All sets` list, a copy-report icon, a `⋯` menu (`Copy report`, `Copy finding`, `Repair PDF container`), Maximize/Restore and Hide. Collapsed, an out-of-date result offers a `Validate again` link.
- Findings are two-line rows (rule ID, set tag, line, then the cleaned message) instead of a table. The detail panel shows the shortened element path with `Show in XML`, and the validator's own details under a collapsed `Technical details`.
- A finding about a missing business term (`BT-34`, named by its rule ID or message, by id or by English name) whose element is not in the XML now shows a ghost line in the XML editor, at the place the schema order gives: a light red line, not part of the text, with the element's start tag in a dashed outline and `Missing: BT-34 Seller electronic address · BR-FR-13 · FR CTC, FR CTC 1.3.1`, and a light red bar beside the line numbers along the element it belongs in. The drawer row reads `Ln n · missing`, the detail panel names the term with a red `Missing` tag, and `Show in XML` puts the caret on the line where the element would go (before, it landed on line 1 for a finding on the root). Ghost lines disappear when the result is out of date. Nothing is inserted into the XML.
- The legacy France CTC set is labelled `FR CTC 1.3.1` instead of `FR CTC old`.
- The Peppol lookup tabs are underlined (a 2px graphite bar under the selected tab, a thin stone line under the row), and `Business Card` and `Document types` show their count in a round badge instead of in brackets in the label.
- Menu separators are one thin light line instead of a thick dark box.
- When a Peppol lookup fails, the Production and Test options keep equal widths and show a short state ("Test: Lookup failed"); the failure reason stays in the result and the tooltip.

---

# Peppol-utils 1.8.1 release notes

Peppol-utils 1.8.1 is a maintenance release.

- An invoice passed on the command line opens at once, so Windows `Open with` > `Peppol-utils` on a `.pdf` or `.xml` file now shows the invoice instead of the empty start screen.
- Dependencies were upgraded within their major lines (Bouncy Castle 1.87, Jackson 2.23.0, Rhino 1.9.2, Kaltblut 0.9.7, DDD 0.9.4, en16931-cii2ubl 4.0.3, Peppol commons 13.2.3, phive-rules 4.7.0 with phive 12.3.0, ph-commons 12.7.1, ph-schematron 10.3.3). Saxon 13 and ph-schematron 11 were not adopted.
- Validation rules, conversion, the strict save flow, the CLI and the privacy rules are otherwise unchanged.

---

# Peppol-utils 1.8.0 release notes

Peppol-utils 1.8.0 redesigns the desktop window around one `Invoice` tab and includes
the 1.7.2 interface polish, which was not published on its own (see below). Validation
and conversion rules, the strict save flow, the worker, the CLI and the privacy rules
are unchanged.

- The tabs are `Invoice` and `XML`. The `Overview` and `Document` tabs become two cards
  of the Invoice tab: a fixed `Overview` card at the left (it scrolls on its own) and
  a `Document` card taking the rest.
- The Overview has five sections: Invoice (number, type code with its UNCL1001 name such
  as `380 (Commercial invoice)`, issue date, line items, currency), Amounts (amount
  due, grand total, tax total), Seller, Buyer, and Format and profile. The type-code
  names are a bundled table, so no network is involved.
- Seller and Buyer each have a `Peppol lookup` button, aligned with the section's
  values, that opens the lookup panel (a third column beside the Document card in a
  wide window, in place of the Document card otherwise) and looks up that party's participant ID at once (every
  click queries again; nothing is cached). It is disabled, with the reason under the
  section, when the party has no electronic address or a non-Peppol scheme. The party
  stays marked while its lookup is open. The top bar's field still looks up any
  participant.
- PDF pages and the invoice rendered from XML show on white paper with a light shadow;
  areas a PDF leaves unpainted no longer show the grey backdrop.
- The rendering's `Render again` and `Save PDF as` move into a `⋯` menu (`More document
  actions`) at the end of the Document toolbar, which keeps one row in a narrow card.
- Removed: the Peppol participant card, `Check participant information`, the Seller and
  Buyer selector, the Document tab and the `Side by side` mode.
- The Document card has an `Original PDF` / `Visualize from XML` switch for a Factur-X
  PDF (the rendering is made only when chosen) and renders a standalone XML on opening
  (locally).
- `About` has two tabs. `Dependencies` lists the libraries bundled in the build with a
  filter, a count and `Copy list`. The list is generated at build time by the
  maven-dependency-plugin `list` goal into `com/facturxutils/desktop/dependencies.txt`
  and added to the native desktop resource metadata.
- Accessible names that changed: the tabs are `Invoice` and `XML`; the view buttons are
  `Original PDF` and `Visualize from XML`; the party buttons are `Peppol lookup, Seller`
  and `Peppol lookup, Buyer`; the rendering's actions sit in `More document actions`.
  `tools/native-desktop/ui-flows.ps1` follows.
- Overview values share one text style (only `Amount due` is bold); Peppol lookup
  identifiers, processes and URLs use the regular text face, with schemes in smaller
  grey text. The Access Point is a collapsible row like the SMP signing certificate,
  open by default, with its status and certificate expiry in the header.
- Selected text in a value no longer shows a focus line, and the selection clears when
  another value is selected. Visualize and Validate show their progress over the
  Document card only. On a wide window the lookup column starts at 30% of the width.
- The native desktop window metadata was regenerated for this layout.

## Also in 1.8.0: the 1.7.2 interface polish

Version 1.7.2 was prepared but not published; its changes ship in 1.8.0.

- Cooler Bench surface tones (`#eceff4`, deeper `#e1e6ed`) and one 16px window gutter.
- The validation line is a result band that follows the verdict; the severity column
  shows an icon only (the word stays its tooltip and accessible name).
- Icons on `Validate`, `Convert`, Seller, Buyer, `Refresh` and the lookup title; the
  Peppol lookup uses a graphite-on-stone tone and its actions are filled in it.
- The desktop shows the `Default` rule set as `Auto` (`Validate with Auto`); core, the
  CLI and saved values still say `Default`.
- The Document view is one toolbar row (switch or title at the left; paging and zoom
  at the right); the XML toolbar drops its `Save as` button (`Menu` and
  `Ctrl+Shift+S` remain). Button labels use a real ellipsis.
- One decision-dialog template (status icon, bold question, filled safe action,
  outlined risky action, button bar on Bench). `Save & review` is now `Save`, the
  save dialog asks `Replace the original invoice?`, and the unsaved-changes dialog
  asks `Save changes before <action>?`. `Enter` still chooses the safe `Cancel`.
- Peppol details, Document types: one flat list (name, process count, status dot)
  instead of nested boxes. An expanded row is one tinted sheet with Identifier, Process
  and Endpoint lines and copy buttons. The type the open invoice is published under
  comes first with a `This invoice` tag. Row accessible names now add the process
  count, the best status and `this invoice`; `ui-flows.ps1` follows.
- Peppol details, Overview, SMP & AP and Business Card: the same flat label and value
  lines as Document types (Slate label column, no nested boxes, hairline-separated
  sections). `SMP & AP` shows the Access Point with its status badge beside the title
  and the URL once, with a copy button. Validity and service dates are one line each, and the
  Business Card heading and per-entity boxes are gone. Accessible names keep their full
  labels; the `Status` row of the Access Point is now the badge.
- Four font sizes, the 400/600/700 weights only, and two corner radii (6px controls,
  8px containers).
- Accessible names that changed: `Validate with Default` is `Validate with Auto`, the
  Save dialog title text is `Replace the original invoice?`, and the buttons that
  ended in `...` now end in `…`. `tools/native-desktop/ui-flows.ps1` follows.

# Peppol-utils 1.7.1 release notes

Peppol-utils 1.7.1 follows 1.7.0 and polishes its desktop window. Validation and
conversion rules, the strict save flow, the worker, the CLI and the privacy rules are
unchanged.

## Desktop window

- The validation drawer is one line: the verdict (`Failed · 13 errors`), the rule set
  and the time. Open, the same line carries `All` / `Errors` / `Warnings` filters with
  their counts, `Copy report` and, for a Factur-X PDF, `Repair PDF container`; the
  findings sit directly under it. The verdict headline, the run line and the
  `Invoice syntax, profile and VESID` section are gone from the drawer (that
  information is on `Overview`, and what each set found is in the line's tooltip).
  A clean run shows one line instead of an empty table and details panel.
- `Validate` is one flat amber button that names its rule set (`Validate · Default`).
  The rule-set menu shows each name with a short description, without globe or flag
  icons.
- `Overview` returns to the 1.6.x layout: Seller and Buyer are rows of the invoice
  card, the `Checks` card and its `Valid?` row are removed, and the Peppol card's
  links read `Look up seller` and `Look up buyer`.
- The top bar shows the profile and `Saved` / `Unsaved` as plain text, the lookup
  field drops its `Ctrl+L` keycap (the shortcut is in its tooltip), and the `Menu`
  drops its uppercase captions. Cards use a 6px radius.
- Peppol lookup opens as a panel on the right half of the window instead of a page
  over the invoice, so the invoice stays visible and usable. The panel has its own
  identifier field and `Look up` button and a `Close` button at its top right (`Esc`
  closes it while focus is inside it); its left edge can be dragged. The top bar's
  field hides while the panel is open. Opening, closing or switching invoices leaves
  the panel as it is. The results header loses its `Refresh` button: `Look up` queries
  both networks again, and the line above the results says when they were checked.
- The native window metadata was regenerated for the new window, and the native
  metadata registers the `Screen.notifySettingsChanged` JNI callback that `glass.dll`
  makes when Windows reports a display or DPI change (without it the window threw
  `NoSuchMethodError` on the JavaFX thread).

# Peppol-utils 1.7.0 release notes

Peppol-utils 1.7.0 follows 1.6.2. It redesigns the desktop window and includes every
change of 1.6.3, which was prepared and tested as release candidates but not
published on its own (its notes follow below). The universal JAR needs Java 25 as
before; the Windows installer ships the native `Peppol-utils.exe`.

## Desktop window

- The left sidebar is replaced by a top bar with a `Menu`, the invoice's profile and saved state, and a Peppol participant field (`Ctrl+L`).
- `Validate` is a split button (the arrow picks `Default` or `France CTC` and validates at once); `Convert` is a menu. The `Conversion` tab is removed.
- The tabs are `Overview`, `Document` and `XML`. `Document` merges the old `PDF` and `Visualize invoice` tabs, with `PDF`, `Rendered from XML` and `Side by side`.
- The `Validation` tab becomes a drawer at the bottom of the invoice. The findings table gains a `Line` column, and the XML gutter marks findings of the last explicit run.
- Unchanged: validation and conversion rules, the strict save flow (which still validates with `Default`), the worker, the CLI and the privacy rules (no network on open, lookups only on an explicit action, nothing cached).
- The save dialog's review button is now `Review findings`; it opens the validation drawer.
- The native window metadata was regenerated for the new window with
  `tools/native-desktop/regenerate-ui-metadata.cmd`.

# Peppol-utils 1.6.3 release notes (shipped in 1.7.0)

Version 1.6.3 was not published separately; these changes ship in 1.7.0.
Peppol-utils 1.6.3 follows 1.6.2. The Windows installer now ships the desktop as one
GraalVM native-image program, `Peppol-utils.exe`. It shows the window and also runs
as its own worker (`--job <dir>`). The universal JAR keeps the JVM worker and needs
Java 25 as before. Validation rules, conversion mappings and the CLI commands are
unchanged from 1.6.2.

## Windows installer

- The installed app is one native executable plus its `javafx\` DLLs, the JDK
  shim DLLs native-image emits and `cacerts`. The jpackage application image, the
  private Java runtime, the application JAR, the `Peppol-utils-worker` JVM launcher
  and the separate `native-worker\` folder are gone. An upgrade from 1.6.x removes
  them.
- Measured on Windows x64: the setup program is 52.9 MB instead of 91.1 MB, and the
  installed folder is 288 MB instead of about 593 MB. The window appears in about
  0.3 s instead of about 1.0 s.
- The installed app has no JVM fallback. If `Peppol-utils.exe` cannot start its
  own worker copy, the operation fails with a message that suggests reinstalling
  or using the universal JAR. A native result is never retried on a JVM.
- The executable carries the application icon, version information and a
  manifest (per-monitor DPI awareness, Common Controls 6, `asInvoker`).
- The window caps the free heap it keeps at 4 MB and runs one full collection
  when it turns idle. In a scripted open-XML, Visualize, Validate and PDF-preview
  workflow, the window settles at about 105 to 108 MB of private working set
  (145 to 167 MB without these settings). The worker exists only while an
  operation runs.

## Fixes

- A Peppol check no longer makes Windows Firewall ask whether to allow the app.
  dnsjava sent the NAPTR DNS query from a UDP socket bound to the wildcard address.
  The query now goes over TCP first, and UDP is used only after a technical TCP
  failure. Lookups stay live, and Production and Test stay independent. This
  applies to the universal JAR too.
- In the native build, the PDF preview of a page that embeds raster, JPEG or
  ICC-profile images no longer stays on "Rendering page".
- In the native build, a validation finding's technical details and a Peppol
  document type (in the Summary participant check and in Peppol lookup) no longer
  stay blank when opened. The image now carries every compiled Direct3D shader;
  it held only the ones the recorded UI flows drew, and a drop shadow at another
  size failed in the render pass. It also registers every Prism shader loader
  and Prism effect peer, which are created by name at run time.
- The native build can start on a machine where Direct3D cannot initialise (a
  virtual machine without a GPU, some remote sessions, a blocklisted driver):
  the image now carries the Prism software pipeline, and the whole window renders
  with it. The UI flows ran on a diagnostic build with software rendering
  forced by `-Dprism.order=sw`. Rendering on a machine without Direct3D
  remains unverified.

## Desktop

- The XML editor uses Consolas as designed (it rendered in Courier New), with
  quieter syntax colours, a lighter gutter and scrollbars without arrow buttons.
  The invoice XML tab and every generated tab share one toolbar layout, with a
  text-size stepper and a compact find bar. A keystroke no longer compares the
  whole document several times.
- The Visualize and PDF toolbars keep their buttons disabled until there is
  something to show.

## Not changed in this release

The known issues listed in the 1.6.2 release notes remain open. On the JVM,
visualization still fails under the ar-SA locale ("Only 8-bit characters allowed").
The Peppol DNS query's UDP fallback remains untested on networks that block
DNS over TCP.

# Peppol-utils 1.6.2 release notes

Peppol-utils 1.6.2 follows 1.6.1. It fixes two problems in the desktop app in 1.6.1. The native worker, validation rules, conversion
mappings and the CLI commands are unchanged from 1.6.1.

## Desktop fixes

- A successful save of the main invoice reloaded it through the path used to open
  another invoice, which removed every generated or converted XML tab without its
  discard confirmation, so unsaved edits in such a tab could be lost. The two save
  paths now keep those tabs open; opening another invoice still closes them after
  the existing unsaved-changes prompt. The regression test covers the reload policy,
  not a live JavaFX window.
- The PDF preview floored its render DPI at 1, so a page declared with a very large
  media box (a 3 KB file can declare 200000 x 200000 points) rendered 2777 x 2777
  pixels, nearly twice the 4,000,000-pixel budget. The DPI may now fall below 1 and
  the raster, including the renderer's round-up of each dimension, is checked
  against the budget. Tests render such a page with PDFBox and fail on the old code.

## Not changed in this release

Three known issues remained in 1.6.2. Choosing
`Save anyway` for malformed XML writes the file but reports a failed save. The native
diagnostic build drops warnings from successful jobs, and the universal JAR may lose
non-ASCII characters of its own path in the worker classpath (not verified).

# Peppol-utils 1.6.1 release notes

Peppol-utils 1.6.1 follows 1.6.0. It fixes problems that the native worker of the
Windows installer had on some inputs and machines. Validation rules, conversion
mappings, the CLI commands and the desktop screens are unchanged from 1.6.0.

## Native worker fixes

- UBL credit notes use their own JAXB package, which the traced scenarios never
  loaded. Converting one failed on the native worker only. The package is now
  registered.
- The scenario set behind the reachability metadata and
  `NativeWorkerEquivalenceTest` now includes credit notes (validate, convert both
  ways, visualize) and a party name with uncovered characters: 175 scenarios in
  total, all identical between the JVM and the native worker. The metadata was
  regenerated with the TEST Peppol lookups; an offline run drops the SMP entries.

## Worker reliability

- The desktop passes `--job .` and starts the worker with the job directory as its
  working directory. A path in the command line reaches a Windows process through
  the ANSI code page, so a profile name with characters it lacks (for example
  Vietnamese letters) stopped both the JVM and the native worker with
  `InvalidPathException`.
- A worker that ends without a result is reported with its exit code and Java
  error class instead of as a corrupt response.
- The `INTERNAL_ERROR` message names only the Java error class: the first line of
  an error message can quote invoice content. The user guide says what to report
  instead.

## Packaging

The installer is about 91 MB and the ProGuard universal JAR 71.8 MB (limit 80,000,000
bytes). The installer is unsigned.

# Peppol-utils 1.6.0 release notes

Peppol-utils 1.6.0 follows 1.5.0. The Windows installer now runs every worker
operation in a GraalVM native-image build of the worker. Validation rules,
conversion mappings, the CLI commands and the desktop screens are unchanged
from 1.5.0.

## Native worker in the Windows installer

- The installer ships `native-worker\peppol-utils-worker.exe`, built with
  GraalVM Community 25 from the same worker entry point as the JVM worker. It
  runs inspection, validation, conversion, visualization and Peppol lookups.
- In a 16-operation benchmark on Windows (median of three runs), the offline
  operations took 6.2 s instead of 23.3 s in total, and the largest worker
  peak working set fell from 386 MB to 282 MB. In the desktop app, validating
  an anonymized XML invoice took 1.1 s instead of 2.9 s and visualizing it
  1.9 s instead of 3.3 s. Peppol lookups stay network-bound.
- `NativeWorkerEquivalenceTest` compares both workers on about 150 synthetic
  scenarios, plus local fixtures and TEST-network lookups: status, messages,
  every finding with its source location, failed test, role and guidance, and
  every output with its syntax and report. PDF outputs are
  compared by page count and extracted text, because they carry a creation
  date. `InvoiceWorkerClientTest` also runs on the native worker. Any mismatch
  is a blocker.
- The installer grows from 49.1 MB to 91.1 MB, and the installed application
  from about 350 MB to 586 MB; the `native-worker` folder takes about 247 MB.
- The first Peppol lookup may raise a Windows Firewall prompt for
  `peppol-utils-worker.exe`. Outbound lookups work without allowing inbound
  access.
- The universal JAR keeps the JVM worker, so it does not get the native
  worker's speed; it shares the fixes below.
  Linux and macOS native builds are scripted and have CI jobs but are not
  verified.

## Fixes

- A worker report larger than the 8 MiB response limit used to fail as a
  corrupt response, and a report with more than 20,000 findings was rejected.
  Such a report is now trimmed in the worker: fatal errors and errors are kept
  first, in their original order, and a `WORKER-REPORT-TRIMMED` notice counts
  the omitted findings. The notice takes their highest severity, so the
  strict-save blocking decision is unchanged. The CLI and the core API always
  return the full report.
- XML that the visualizer cannot render now fails with a stable message
  instead of the JVM's internal `NullPointerException` text.
- Every worker runs in its private job directory. JVM workers receive absolute class paths.

## Build

- `build-desktop-windows-installer.cmd` needs GraalVM Community 25 in
  `GRAALVM_HOME` and the Visual Studio C++ build tools. `build-native-worker.cmd`
  and `build-native-worker.sh` build the worker on its own.
- With `SIGNTOOL_EXE` and `SIGN_CERT_SHA1` set, the installer build also signs
  `Peppol-utils.exe`, `Peppol-utils-worker.exe`, the native worker and the
  `java.dll`/`jvm.dll` shims that native-image generates.
- `KEEP_APP_IMAGE_DIR` keeps a copy of the application image for smoke tests.
- A new `native-worker.yml` workflow builds the native worker and runs its
  equivalence test on Windows and Linux, and on macOS when started manually.

## Requirements and start

Run the universal JAR with Java 25:

```text
java -jar peppol-utils-1.6.0.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64 and macOS
Intel/Apple Silicon. The Windows installer is x64 only.

# Peppol-utils 1.5.0 release notes

Peppol-utils 1.5.0 is a performance release that follows 1.4.1. It lowers the
desktop app's memory use. Validation rules, conversion mappings, the CLI
commands and the desktop screens are unchanged from 1.4.1.

## Memory

In a measured workflow that opens a standalone XML invoice, visualizes it,
validates it and runs a Peppol check, the window process settles at about
217 MB of private working set instead of about 317 MB in 1.4.1.

- The window JVM runs on the C1 JIT compiler only
  (`-XX:TieredStopAtLevel=1`), which avoids the C2 compiler's memory.
  Validation, conversion and visualization workers keep the default tiered
  compiler; the Windows app image starts them through a new
  `Peppol-utils-worker` launcher.
- Explicit Peppol lookups run in a one-shot worker process. One worker per
  check runs every party and environment of that check concurrently and
  receives only participant identifiers, never invoice content.
- Business Cards are fetched with Apache HttpClient 5, so `java.net.http` is
  no longer used.
- Opening a standalone XML invoice parses it once, and its VESID label comes
  from a build-generated catalog instead of the phive validation registry.
- An edited standalone XML invoice is validated once per save, in a worker.
- A PDF or visualization page preview is kept only while its tab is shown, and
  a page renders within a 4-megapixel budget.

## Behaviour changes

- Peppol lookups are always live. The 15-minute result cache is removed, so a
  repeated check queries the network again.
- New core API: `FacturxService.openXmlWithAnalysis(Path)` returns an
  `OpenedXmlInvoice`, and `FacturxService.overwriteXml(target, xml, options,
  validator)` takes an `XmlSaveValidator`. Existing methods are unchanged.
  Strict-save blocking is unchanged.

## Requirements and start

Run the universal JAR with Java 25:

```text
java -jar peppol-utils-1.5.0.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64 and macOS
Intel/Apple Silicon. The Windows installer is x64 only.

# Peppol-utils 1.4.1 release notes

Peppol-utils 1.4.1 is a fix release that follows 1.4.0. It restores Peppol
lookups in the Windows installer and makes both downloads smaller. Validation
rules, conversion mappings, the CLI commands and the desktop workflow are
unchanged from 1.4.0.

## Windows installer

- Peppol lookups work again in the installed app. The 1.4.0 private runtime
  left out `jdk.naming.dns`, because the JDK 25 jpackage default drops service
  modules, so every lookup failed with `TRY_AGAIN: network error`. The build
  now lists the runtime's service modules and fails if one is missing.
- The installer is about 49 MB instead of 96 MB. Its private runtime keeps only
  the modules the app uses, and the JAR inside it is stored uncompressed so
  that the installer's solid LZMA2 compression can work across files. The
  installed app takes about 360 MB on disk instead of about 230 MB.

## Universal JAR

- The ProGuard JAR is 71.8 MB instead of 75.5 MB. The XSD/XSLT resources of
  superseded EN 16931, ZUGFeRD, Factur-X, France CTC and Flux 1/Flux 10 rule
  versions that validation never selects are no longer bundled. Every
  XRechnung and Peppol version is kept, and validation results are unchanged.
  The CLI JAR still bundles every version.

## Requirements and start

Run the universal JAR with Java 25:

```text
java -jar peppol-utils-1.4.1.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64 and macOS
Intel/Apple Silicon. The Windows installer is x64 only.

# Peppol-utils 1.4.0 release notes

Peppol-utils 1.4.0 moves the toolchain and the desktop runtime to Java 25 and
refreshes the workbench. Validation rules, conversion mappings and the CLI
commands are unchanged from 1.3.1.

## Java 25 and packaging

- The build uses JDK 25 and JavaFX 25.0.4. The core and CLI modules still
  compile for Java 21; the desktop compiles for Java 25 because JavaFX 25
  requires Java 23 or newer, so **the universal desktop JAR needs a Java 25
  runtime**. Java 21 can no longer start it.
- Release artifacts are built with ProGuard 7.10.0 and `proguard-core` 9.4.0.
- The Windows installer is built with Inno Setup 7.1.0 as a 64-bit setup that
  runs only on x64 Windows, and bundles a private Java 25 runtime.

## Desktop

- `Conversion` shows its actions as cards in `Convert syntax` and
  `Generate a document` groups, each with a distinct icon, a format route such
  as `UBL → CII`, and a written reason when it cannot run for the open XML.
- The rail keeps one amber command at a time: `Open invoice` until an invoice
  is open, then `Validate`.
- The selected workbench tab is underlined instead of filled, the Peppol detail
  tabs form a segmented control, the type scale uses four Segoe UI sizes, and
  page and zoom controls use icon buttons.
- Finding descriptions drop a rule-ID prefix that repeats the `Rule` column,
  the `Set` column is hidden for single-set reports, and the profile selector
  sits under the `Validation` heading without a duplicate label.
- A long Guideline value in the Summary no longer reserves an extra empty line.

## Requirements and start

Run the universal JAR with Java 25:

```text
java -jar peppol-utils-1.4.0.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64 and macOS
Intel/Apple Silicon. The Windows installer is x64 only.

# Peppol-utils 1.3.1 release notes

Peppol-utils 1.3.1 is a fix release that follows 1.3.0. Validation rules,
conversion mappings, the CLI commands and the bundled libraries are unchanged
from 1.3.0.

## Desktop fixes

- `Visualize` and `XML to PDF` no longer fail when the `Visualize invoice` tab
  has not been opened yet. Unexpected internal errors are reported in plain
  words with a next step, and the technical details stay available.
- Converted and generated XML tabs read `Unsaved` until they are saved; closing
  the app or opening another invoice asks before discarding them. The status
  pill follows the selected tab.
- The app starts on a `No invoice open` screen with an `Open invoice` button.
- The status bar returns to `Ready.` after background work.
- Validation findings fill the space under the verdict; invoice syntax,
  profile and VESID move to a collapsed section.
- The XML find bar puts its buttons on a second row when the window is too
  narrow, instead of cutting them to `...`.
- `XML to PDF` uses the neutral action colour.
- The sidebar rail and focused tab are calmer: `Open invoice` is the one
  primary command.

## Saving and core fixes

- A backup is restored only if its copy completed, so a failed backup can no
  longer overwrite the original invoice. `Save as` uses the same
  backup-and-restore as in-place saves.
- The UBL grand total is read from `TaxInclusiveAmount`; `PayableAmount`
  remains the amount due.
- Every XML serializer uses the hardened transformer factory, XML file reads
  are bounded during the read itself, and a cancelled Business Card read keeps
  the thread's interrupt flag.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-1.3.1.jar
```

The universal JAR and Windows installer support the same platforms as 1.3.0.

# Peppol-utils 1.3.0 release notes

Peppol-utils 1.3.0 is a desktop polish, accessibility and performance release
that follows 1.2.0. The `com.facturxutils` core API, the CLI, validation and
conversion behaviour, and the bundled libraries are unchanged from 1.2.0.

## Desktop usability

- The left sidebar collapses to icons in a narrow window or at a large
  interface zoom, so the work area keeps its room. Tooltips and accessible
  names stay, and the profile icon's tooltip names the current validation
  profile.
- Focus outlines show only while working from the keyboard, as a crisp 2 px
  stroke; clicking a button, tab or sidebar command with the mouse no longer
  leaves a blurred halo.
- `Ctrl+Tab` / `Ctrl+Shift+Tab` switch tabs from any field or value, and
  `Ctrl+F` opens the find bar from the tab strip or sidebar while an XML tab is
  shown.
- Prompt text meets contrast, and the participant ID example stays visible
  under the lookup field while typing. Selected Peppol party text stays above
  4.5:1 on the selection fill.
- The Peppol card updates in place: results and party or environment choices
  replace only the selected party's detail card instead of rebuilding the
  whole panel.

## Screen readers

- A finished Peppol check or participant lookup sums up its Production and
  Test results in the status bar, and `Esc` returns focus to where you were.
- While a lookup runs, focus waits on a named progress indicator that is read
  as `Checking Peppol participant information` rather than `0% progress`.
- The XML Find result is a `Tab` stop named `Find result: ...`, and leaving a
  tab by any route gives focus to the tab header instead of the next stray
  control.
- Peppol detail tabs carry their visible count in the accessible name.

## Performance and zoom

- The first XML syntax highlight of a document is computed off the JavaFX
  thread, so a large invoice no longer freezes the window right after it opens.
- The Peppol marks, Production/Test radio buttons and spinners follow the
  interface zoom, and Peppol document identifiers fall back to Courier New,
  then monospace.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-1.3.0.jar
```

The universal JAR and Windows installer support the same platforms as 1.2.0.

# Peppol-utils 1.2.0 release notes

Peppol-utils 1.2.0 is a desktop usability and accessibility release. The
`com.facturxutils` core API, the CLI, validation and conversion behaviour, and
the bundled libraries are unchanged from 1.1.0.

## Validation results and dialogs

- A validator that cannot run shows a distinct `Validation could not run` state
  with `Retry` instead of an old report, and changing the validation profile
  marks the report out of date. Automatic CDAR profile switches are announced.
- Findings sort blocking-first and the first blocking finding is selected. They
  can be filtered by severity and validation set, located with `Show in XML`
  (`Enter`, double-click or the row menu), and copied with `Copy finding` or
  `Copy report`.
- Dialogs that could lose work never take `Enter` as their default: `Enter` or
  `Esc` chooses `Cancel` / `Keep working`. Failures show a short cause and what
  to try next, with the technical message under `Show Details`. The invalid-save
  dialog leads with error and warning counts per validation set and offers
  `Review in Validation tab`.

## Keyboard, zoom and cancelling

- `Ctrl+O`, `Ctrl+S`, `F5` / `Ctrl+Enter` and `Ctrl+Tab` / `Ctrl+Shift+Tab`
  open, save, validate and switch tabs.
- `Ctrl+=`, `Ctrl+-` and `Ctrl+0` zoom the whole interface between 80% and
  160%; the zoom is remembered between sessions.
- Validation, opening, conversion and visualization show a
  `Cancel` button under the progress indicator (also `Esc`). Saving and
  repairing still run to completion so the original file can be restored.

## Desktop accessibility and responsiveness

- Control outlines meet 3:1 contrast, XML comments and line numbers meet 4.5:1,
  and the selected workbench tab, Peppol detail tab and validation row carry an
  underline or bar instead of relying on a tint.
- When Windows High Contrast is on, the stylesheet maps its colour tokens onto
  the platform palette. JavaFX 21 has no public high-contrast API, so the app
  detects the Modena high-contrast theme by resolving `-fx-base`.
- Format XML and the syntax highlighting of generated documents no longer run
  on the JavaFX thread; every XML editor is read-only and `Ctrl+Tab` is ignored
  while a background operation runs.
- A finished validation moves keyboard focus to the verdict unless the user has
  already moved on.
- Fixed pixel widths (conversion buttons, field labels, validation table
  columns, error and About dialogs) follow the interface zoom.
- XML editors report their text, caret, selection and lines to screen
  readers, and read-only summary, validation and Peppol values are named by
  their labels.
- Generated and converted XML tabs gain `Ctrl+F` search, `Copy XML`, a
  `Close tab` button and `Ctrl+W`.
- The Validation tab fits narrow windows and large zoom levels: the detail
  panel moves under the table, the filters wrap, the Validation set column is
  hidden when the table is narrow, and the tab scrolls instead of clipping.
- The Peppol `Document types` tab builds each document type's details when it
  is first expanded, so a participant that publishes many document types no
  longer stalls the window when the tab opens or the party or environment
  changes.
- When Peppol results are rebuilt, keyboard focus returns to the Seller/Buyer
  box, `Check` button or lookup control that had it, instead of jumping to the
  first control in the window.
- The selected Seller/Buyer box carries a filled mark and a stronger edge, so
  it no longer relies on a faint tint (or, in High Contrast, on tint alone),
  and a long party name or participant ID in the selected box is no longer
  cut off.
- Production/Test marks distinguish a failed lookup (`!`) from one not yet run
  (`–`), and hovering an environment shows its full result.
- `Copy invoice ID` reports in the status bar, out-of-date validation rows
  keep their hover highlight, `Tab` no longer moves to controls behind the
  progress overlay, and the Peppol `Access Point` and `SMP` panes are announced
  with their URL and status.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-1.2.0.jar
```

The universal JAR and Windows installer support the same platforms as 1.1.0.

# Peppol-utils 1.1.0 release notes

Peppol-utils 1.1.0 keeps the compatible `com.facturxutils` core API and the
1.0.0 workflows while upgrading the bundled validation and conversion
libraries.

## Dependency upgrades

- Helger phive rules 4.6.3, DDD 0.9.0, peppol-commons 13.2.1, ph-commons
  12.5.1, and ph-schematron 10.2.0.
- Mustangproject 2.26.0, `en16931-cii2ubl` 4.0.2, and `en16931-ubl2cii`
  3.0.1. CII-to-UBL conversion now uses the UBL 2.1 converter.
- JavaFX 21.0.12, Jackson 2.22.4, HttpClient 5.6.5, and Maven build-plugin
  updates.

## Validation routing

- Factur-X, ZUGFeRD, France CTC, Flux 1, and Flux 10 rule sets are resolved
  from the highest version registered in the bundled phive rules instead of
  hard-coded versions: currently Factur-X 1.0.9-2, ZUGFeRD 2.5.2, France CTC
  1.4-04, and Flux 1/Flux 10 1.1.
- With `France CTC` selected, Factur-X BASIC WL, EN 16931, and EXTENDED
  documents use the dedicated `fr.ctc:facturx-*` rule sets. Their legacy
  layer continues to use `fr.ctc:cii:1.3.1` or `fr.ctc:extended-cii:1.3.1`.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-1.1.0.jar
```

The universal JAR and Windows installer support the same platforms as 1.0.0.

# Peppol-utils 1.0.0 release notes

Peppol-utils 1.0.0 keeps the compatible `com.facturxutils` core API and the
0.9.0/0.8.0 low-resource foundation while improving maintainability without
changing the supported invoice behavior.

## Internal service decomposition

- The implementation behind the public `FacturxService` facade is split into
  focused collaborators for the existing parsing/XML, validation, conversion,
  PDF/container, and save responsibilities.
- The public facade, `com.facturxutils` packages, validation findings, strict
  save guarantees, and desktop/CLI workflows remain behavior-compatible. The
  refactor is intended to make future changes safer without changing the
  current contract.

## Invoice editing and safe-save improvements

- A Factur-X PDF can be saved after an explicit `Save anyway` choice when the
  edited XML is well-formed but has schema, profile, or Schematron/business-rule
  findings. The embedded XML must remain readable, and the rewritten hybrid PDF
  must still pass Factur-X BR-HYBRID/XMP, attachment, and PDF/A-3 validation.
- Validation and save-failure dialogs are resizable and scrollable and show the
  complete available rule code, message, location, artefact, failed test, and
  validator role instead of cutting off long findings.
- PDF re-embedding continues to use Mustangproject's
  `ZUGFeRDExporterFromA3`. A sanitized PDFBox staging retry can rebuild XMP and
  output-intent metadata, remove only stale Factur-X attachment references,
  remove an empty AcroForm with no fields or widget annotations, and replace
  unembedded Standard-14 Helvetica/Times-family fonts with mapped embedded
  TrueType fonts, including fonts in nested form resources. Non-empty forms,
  widgets, signatures, arbitrary fonts, and unmappable fonts remain protected by
  final Kaltblut/veraPDF validation.
- The Validation tab provides a separate PDF-container repair action that
  preserves the embedded XML and writes a validated `-repaired.pdf` copy
  without overwriting the source.

## Retained 0.9.0 and 0.8.0 low-resource foundation

Peppol-utils 0.8.0 reduced startup contention, oversized PDF allocations, and repeated XML parsing. The 0.9.0 release carried those
improvements forward, and they remain part of 1.0.0:

- Heavy validation, conversion, and XML-to-PDF visualization now execute in bounded, one-shot local workers. The desktop verifies worker outputs before using them and releases the worker process after each operation.
- The desktop opens at a centered working size instead of maximizing before its
  first JavaFX pulse.
- Validation registries, DDD profile detection and feature tabs initialize on demand.
- Windows installer and universal-JAR launches use a 32 MiB initial heap, a
  512 MiB maximum heap, a 64 MiB code cache, and heap free-ratio settings that
  return unused committed memory sooner. Explicit universal-JAR JVM overrides
  are preserved.
- The universal launcher exits after starting the native-configured child JVM;
  it no longer consumes a second JVM for the lifetime of the app.
- PDF previews render for the visible viewport with a six-million-pixel ceiling
  and share the PDFBox ARGB pixel array with JavaFX through `PixelBuffer`.
- Interactive XML refresh performs one hardened parse per revision. Documents
  above one million characters use an unhighlighted large-document mode.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-1.0.0.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64, and macOS
Intel/Apple Silicon. The Windows installer includes its own private Java 21
runtime; run the setup EXE and launch Peppol-utils from the installed shortcut.

For workflows and troubleshooting, see [the user guide](README.md).

# Peppol-utils 0.9.0 release notes

Peppol-utils 0.9.0 keeps the compatible `com.facturxutils` core API and the
0.8.0 low-resource foundation while improving edited-XML save recovery and
PDF/A-3 diagnostics for Factur-X work.

## Invoice editing and safe-save improvements

- A Factur-X PDF can be saved after an explicit `Save anyway` choice when the
  edited XML is well-formed but has schema, profile, or Schematron/business-rule
  findings. The embedded XML must remain readable, and the rewritten hybrid PDF
  must still pass Factur-X BR-HYBRID/XMP, attachment, and PDF/A-3 validation.
- Validation and save-failure dialogs are resizable and scrollable and show the
  complete available rule code, message, location, artefact, failed test, and
  validator role instead of cutting off long findings.
- PDF re-embedding continues to use Mustangproject's
  `ZUGFeRDExporterFromA3`. A sanitized PDFBox staging retry can rebuild XMP and
  output-intent metadata, remove only stale Factur-X attachment references,
  remove an empty AcroForm with no fields or widget annotations, and replace
  unembedded Standard-14 Helvetica/Times-family fonts with mapped embedded
  TrueType fonts, including fonts in nested form resources. Non-empty forms,
  widgets, signatures, arbitrary fonts, and unmappable fonts remain protected by
  final Kaltblut/veraPDF validation.
- The Validation tab provides a separate PDF-container repair action that
  preserves the embedded XML and writes a validated `-repaired.pdf` copy
  without overwriting the source.

## Retained 0.8.0 low-resource foundation

Peppol-utils 0.8.0 reduced startup contention, oversized PDF allocations, and repeated XML parsing. Those improvements remain part of
0.9.0:

- Heavy validation, conversion, and XML-to-PDF visualization now execute in bounded, one-shot local workers. The desktop verifies worker outputs before using them and releases the worker process after each operation.
- The desktop opens at a centered working size instead of maximizing before its
  first JavaFX pulse.
- Validation registries, DDD profile detection and feature tabs initialize on demand.
- Windows installer and universal-JAR launches use a 32 MiB initial heap, a
  512 MiB maximum heap, a 64 MiB code cache, and heap free-ratio settings that
  return unused committed memory sooner. Explicit universal-JAR JVM overrides
  are preserved.
- The universal launcher exits after starting the native-configured child JVM;
  it no longer consumes a second JVM for the lifetime of the app.
- PDF previews render for the visible viewport with a six-million-pixel ceiling
  and share the PDFBox ARGB pixel array with JavaFX through `PixelBuffer`.
- Interactive XML refresh performs one hardened parse per revision. Documents
  above one million characters use an unhighlighted large-document mode.

## Requirements and start

Run the universal JAR with Java 21:

```text
java -jar peppol-utils-0.9.0.jar
```

The universal JAR supports Windows x64, Linux x64/ARM64, and macOS
Intel/Apple Silicon. The Windows installer includes its own private Java 21
runtime; run the setup EXE and launch Peppol-utils from the installed shortcut.

For workflows and troubleshooting, see [the user guide](README.md).

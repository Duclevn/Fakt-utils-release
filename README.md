# Fakt-utils

Open, edit, validate and convert Factur-X / ZUGFeRD PDFs and CII or UBL XML invoices. You can create a fictional invoice to try the app or use the JSON command line interface for automation.

**[Download Fakt-utils](https://github.com/Duclevn/Fakt-utils-release/releases/latest)** · [Install](END_USER_GUIDE.md#install) · [Verify a download](END_USER_GUIDE.md#verify-a-download) · [User guide](END_USER_GUIDE.md) · [Release notes](README-RELEASES.md)

- On Windows x64, use the installer or [Microsoft Store](https://apps.microsoft.com/detail/9n5h0wng3qsj). The installer includes the native app.
- On macOS (Apple Silicon), Linux (x64 or ARM64) or Windows x64, use the universal JAR with Java 25.0.5.1 or a later Java 25 update.

**Privacy.** Invoice processing stays on your computer. Only an explicit Peppol lookup, Peppol Directory search or update check uses the network. [See what each sends](END_USER_GUIDE.md#privacy).

## Build and contribute

Start with the [build requirements](#requirements), [desktop](#desktop-application), [CLI](#cli) or [tests](#tests-and-ci). The core provides a reusable Java API. Each public release adds one source snapshot. GitHub Actions builds the downloads from its tag and prepares a draft for owner review.

Fakt-utils uses the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE), [third-party terms](legal/THIRD-PARTY-NOTICES.txt), [contributing](CONTRIBUTING.md) and [private security reporting](SECURITY.md).

## Version 2.4.5

Fakt-utils is now open source under the [Apache License 2.0](LICENSE). GitHub Actions builds public downloads from the release tag in [Duclevn/Fakt-utils-release](https://github.com/Duclevn/Fakt-utils-release). Each download comes with a SHA-256 file and a build provenance attestation.

[Verify a download](END_USER_GUIDE.md#verify-a-download) by comparing its SHA-256 digest and running `gh attestation verify FILE --repo Duclevn/Fakt-utils-release` with the downloaded filename.

Invoice processing and commands are unchanged. About and the Windows installer show the new license. ProGuard still removes unused code and keeps the original class names and source filenames in stack traces.

The first public builds found two Windows faults, fixed in 2.4.5. Under Run as administrator, or with UAC turned off, Windows makes the Administrators group the owner of new files, and every worker task failed with "Desktop state is not owned by the current user"; `DesktopFileSecurity` now claims group-owned desktop state for the current user before narrowing its ACL. `CommandLinePaths` now also finds a path that passes through a short (8.3) name such as `C:\Users\RUNNER~1`, which no directory listing shows.

<details>
<summary>Version highlights and feature history</summary>

## Version 2.4.4

The desktop prepares invoice controls as a file opens. It retains the current PDF page for up to 1.5 seconds during a switch to the source XML. PDF rendering prioritizes visible pages and limits each raster to four million pixels. After panning stops, a higher-resolution view of the visible area can share the 16-million-pixel prefetch budget. Local syntax highlighting falls back to a full scan for structural edits. Invoice analysis still uses the complete XML.

See [the release notes](README-RELEASES.md) for changes in this version.

## Version 2.4.2 highlights

Version 2.4.2 fixes three problems found in 2.4.1.

- Links no longer freeze the window. `openExternalLink` hands an https page to the operating system's opener from a background thread (`ExternalLinks`: `rundll32 url.dll,FileProtocolHandler` on Windows, `open` on macOS, `xdg-open` elsewhere). `java.awt.Desktop.browse` on the JavaFX application thread froze the native Windows window for good, which hit `About` > `Check for updates` > `Open the Store page` and the About links.
- `France CTC` > `Rule set` offers the older France CTC releases for a Factur-X PDF too. The `fr.ctc:facturx-*` sets start with 1.4-04, so an older release (1.3.1 in the desktop build) runs the French rules of that release's CII set on the PDF's XML (`fr.ctc:extended-cii` for Factur-X EXTENDED; `FacturxDocumentIdentitySupport.franceCtcOlderReleaseArtifactId`) beside today's Factur-X rules, which stay the first layer, so a Factur-X EXTENDED error does not vanish under 1.3.1.
- JavaFX moves from 25.0.5.1 to 27.0.1.1. JavaFX 25 on Windows ignores `WM_DPICHANGED` (JDK-8346281, JDK-8371302, fixed in 26 and not backported), so a window moved to a display with another scale, or kept open while a monitor was plugged in or out, kept its old layout and its controls overlapped until the app was restarted. `HeaderBar` and `StageStyle.EXTENDED` are final in 27: `setPrefButtonHeight` became `setSystemButtonHeight`, the system insets are read per stage, and the window buttons follow a colour scheme (`HeaderBar.setSystemColorScheme`, set from the title bar's colour) instead of the scene fill. JavaFX 27 also honours Windows' `Animation effects` setting, which JavaFX 25 reported as on even when it was off; with it off the app shows no panel motion and no falling snow.

## Version 2.4.1 highlights

Version 2.4.1 is ready for ZUGFeRD 2.6 / Factur-X 1.10, in force from 2027-01-04, and serves Germany as well as France.

- Kaltblut 1.1.0 and `phive-rules` 5.1.2 bring the ZUGFeRD 2.6 / Factur-X 1.10 rules. Every rule set now defaults to the newest version in force on the day (`VesRegistries.inForce`); a release registered before its start date stays selectable under `Rule set`.
- PDF validation passes Kaltblut that day and the seller's and buyer's countries, so the 2.6 container rules (BR-HYBRID-16 to -22) and the country rules apply; between two German parties BR-FX-DE-03 turns the hybrid container findings into warnings.
- The PDFs the app writes give the XML the AFRelationship its profile needs (`Data` for MINIMUM and BASIC WL, `Alternative` otherwise) and, for the XRECHNUNG profile, name the XRechnung version as `fx:Version` from 2027-01-04.
- Factur-X and ZUGFeRD are named together: the badge reads `Factur-X / ZUGFeRD hybrid PDF` and `Convert` > `To Factur-X / ZUGFeRD PDF`.
- `Convert` > `To ZUGFeRD XRECHNUNG PDF` (`FacturxService.convertToZugferdXRechnung`, worker `CONVERT_TO_ZUGFERD_XRECHNUNG`) makes the hybrid German public buyers take from a Peppol BIS, EN 16931 or XRechnung invoice. It changes only BT-24 and refuses, with the failed rules, an invoice that does not meet XRechnung 3.0; it never fills a value in.
- `New test invoice` offers `ZUGFeRD XRECHNUNG (PDF)` for Germany.
- `France CTC` has `Rule set` too: the France CTC layer can run 1.3.1 instead of 1.4-04 (the `ruleSetVersion` names a France CTC release; the first layer keeps its default, so the result is today's base rules plus the French layer of 1.3.1, not the whole verdict of 1.3.1, which came with EN 16931 1.3.15). Factur-X PDFs had one France CTC release until 2.4.2.
- Peppol lookup: a BT-23 that is not a process URN (France's `S1`, `B1`…) leaves the transport process unresolved instead of failing the comparison (`PeppolService.isPeppolProcessUrn`), and the summary's active Billing endpoint checks the processes the code list allows for the document type, so PINT and the French processes count.
- `xrechnungSpecification` turns an XRechnung of any release into XRechnung 3.0, whose rules the CII must then pass.
- Christmas: `ChristmasDecor.startScene` draws a snowy village in flat layers (mountains, far forest, houses, chapel and lamps, a decorated tree with presents, a snowman) under a twinkling garland of lights, with snow crystals at the sides; the start card has `cornerBough` and the logo `logoHat`; the start screen's `Open invoice` is cranberry and `Convert` is pine. The XML gutter row is opaque (`.xml-gutter`), and the Convert items have no trailing dots.

## Version 2.4.0 highlights

Version 2.4.0 renames the product from Peppol-utils to Fakt-utils, because the Microsoft Store refused a name that made the app look as if it came from the Peppol organisation. Nothing else changes for users.

- The window, About page, messages, the CLI (`fakt-utils-cli-<version>.jar`), the universal JAR (`fakt-utils-<version>.jar`), the Windows program (`Fakt-utils.exe`) and the setup (`Fakt-utils-<version>-windows-x64-setup.exe`) carry the new name. The setup keeps its `AppId`, so it upgrades an installed Peppol-utils in place, keeps its folder and removes `Peppol-utils.exe` and the old shortcuts (`[InstallDelete]`).
- Kept for compatibility: the `facturx-*` modules, `com.facturxutils`, `~/.peppol-utils`, the Java Preferences, the `peppolutils.*` properties, the CSS/icon file names, the MSIX Identity and the Inno `AppId`.
- `About` > `Check for updates` and the About page point to `github.com/Duclevn/Fakt-utils-release`. An installed 2.3.x or older still asks `github.com/Duclevn/Peppol-utils-release/releases/latest` and accepts only a redirect to a release tag of that repository, without following redirects: if the old repository is renamed, GitHub's rename redirect points elsewhere and the old `Check for updates` reports an error. Old installs learn about 2.4.0 only while `Peppol-utils-release` itself has a `v2.4.0` release.
- The window title's tagline is `Check, edit and convert e-invoices` (`APP_TAGLINE`); the app no longer calls itself a workbench, a word another Store app has in its name.
- `MSIX`: the package `DisplayName` is `Fakt-utils`, which must be reserved in Partner Center before the upload.

## Version 2.3.3 highlights

Version 2.3.3 includes fixes, clearer screens and less code.

- A conversion reports a lost value even when the same text was kept elsewhere in the result (`ConversionLoss` counts each value). `Save anonymized copy` never replaces a file it added an extension to, nor an open file (`newFileTarget`).
- The CLI refuses a missing or surplus argument and output it cannot write, as a JSON error with exit code 2. The Directory parser stops reading at its caps.
- The drawer's verdict and counts are never cut off; the code lists mark only codes that are not active; a wrong electronic address in the Overview reads as a warning; the start screen lists what an open invoice offers as words; closing the lookup clears a party name that was never sent and restores the status line.
- Warning text meets 4.5:1 in Light and Christmas, and links and the More menus show the keyboard ring.
- Dead code, unread style classes and colour tokens are gone; the worker's typed results share one bounded codec; the JavaFX tests start through one `FxToolkit` that fails, rather than skips, on a broken start-up.

## Version 2.3.2 highlights

Version 2.3.2 reports schema errors that were missed, shows more of each party and adds a right-click menu to the XML editor.

- Every rule set reports its XSD errors with the code `XSD` and the XPath of the element (`SchemaErrorLocator`); France CTC no longer drops the D22B schema errors of its second layer, and a layer whose rules were skipped adds a `RULES-NOT-RUN` notice, shown as `rules not run`.
- The Overview shows each party's name, VAT ID or tax number, country and participant ID (`XmlInvoiceAnalysis.parties`, `InvoicePartyDetails`).
- A right-click in the XML editor offers Copy, Paste and a Peppol lookup of the selection (`XmlEditorMenu`): a four-digit `schemeID` on its line gives a live lookup, other text a Directory search, sent only when chosen.
- Christmas is flat like the other themes, and Light's XML editor is a step darker than the slate card.

## Version 2.3.1 highlights

Version 2.3.1 makes the window smoother and quicker to respond.

- The mouse wheel glides in every scroll pane, list, table and XML editor, as far at every display scale (`WheelGlide`, Windows only).
- On `New test invoice`, a change of type, country or amount no longer moves the fields.
- An edit in a large XML no longer copies the document for every line, and the window frees memory only while the user pauses (`IdleHeapRelease`).
- The Validation line is plain in Light and Christmas too; the badge alone has the verdict's colour.
- Panels and pages fade in (`Motion`), short work shows no scrim, and PDF pages keep their image while zooming and their place between tabs. Details are in `README-RELEASES.md`.

## Version 2.3.0 highlights

Version 2.3.0 makes test invoices and Factur-X PDFs, starts on a new screen and checks for updates on request.

- `File` > `New test invoice (beta)` (`Ctrl+N`) makes a basic invoice or credit note for Austria, Belgium, France, Germany, Italy, Poland, Spain or the United Kingdom, saves it, opens it and validates it.
- `Convert` > `To Factur-X PDF` makes a Factur-X PDF from a CII or UBL invoice; its pages are drawn from the CII XML it carries.
- Every conversion compares both documents and lists the values that are missing (`FacturxService.contentLostByConversion`).
- The start screen offers the commands that need no invoice, the recent files and what can be done with an open invoice.
- `About` > `Check for updates` asks GitHub for the newest release, only when it is chosen.
- Flux 1 and Flux 10 use the 1.2 rules (`phive-rules` 5.1.1, phive 13.0.2). Details are in `README-RELEASES.md`.

## Version 2.2.3 highlights

Version 2.2.3 makes text easier to read, tidies the window and gives macOS its own menu bar.

- Text is smoothed in both directions on Windows, so enlarged XML no longer has broken strokes. Light's XML tags are a softer gold, and `File`, `Tools` and `About` are larger and a little thicker.
- `Convert` and `Validate` have one width and a line before the arrow. The title bar starts with `File`, without the logo, and the search is in the middle of the window.
- `Tools` > `Peppol code lists`: the table ends where the search ends. The gaps that resize panels no longer draw a line.
- On macOS, the menus are in the menu bar at the top of the screen and the title bar has the height in which macOS centres its window buttons. Details are in `README-RELEASES.md`.

## Version 2.2.2 highlights

Version 2.2.2 fixes finding cards that could not be read near the end of the XML, steadies the code lists page and refines the look.

- A finding card near the end of the XML can be scrolled to its end, also in a low window or with `Technical details` open.
- `Tools` > `Peppol code lists`: the search keeps its place and two thirds of the page in every list, `Ctrl+Tab` puts the cursor in the next list's search, and long identifiers show their last line.
- Every corner of the logo, the fold included, is rounded alike. Scroll bars are drawn half as wide.
- A click outlines a field or a list with 1px instead of 2px, and the Validation drawer's `Validate your invoice` has the colour of `Validate`. Details are in `README-RELEASES.md`.

## Version 2.2.1 highlights

Version 2.2.1 refines the look of 2.2.0 and makes the panels easy to resize.

- Light shows the Document card in slate instead of black, with gold, clay and green XML and a light finding card. `Validate` is gold, `Convert` brick red and `Open invoice` blue.
- The XML editor's text is 14px on the same 20px line, and the size chosen with `−` and `+` is remembered.
- State badges (`Failed`, `Passed`, `Active`, `Missing`…) are outlines in the colour of their state in every theme.
- The whole gap above the Validation drawer and beside the Peppol lookup resizes the panels; it was 0 and 1 pixel wide.
- Pointing at a control no longer draws a box around it. Details are in `README-RELEASES.md`.

## Version 2.2.0 highlights

Version 2.2.0 adds a command palette and collapsible XML elements, puts the theme menu in the title bar, shows documents on a dark ground in Light and fixes validation results that could stay out of sight.

- `Ctrl+Shift+P` opens the command palette: type a few letters to find and run a command, `#` to search the bundled code lists, or `@` to look up a participant ID or search the Peppol Directory.
- The XML editor collapses and expands elements with a chevron beside the line number, `Ctrl+Shift+[` and `Ctrl+Shift+]`, or the command palette. The text, Save, Find and validation are unaffected.
- Light shows the Document card (XML, Original PDF, Visualize from XML) in the Dimmed theme's colours, the title bar's Peppol search field stays while the lookup is open, and the title bar of Light and Dark takes the logo's blue and gold, with the logo drawn in gold lines.
- The theme button beside the window buttons opens a menu of Light, Dark, Dimmed and Christmas and replaces the button in the status bar. Dimmed uses Monokai Dimmed colours throughout the workbench, including a grey title bar and matching XML syntax.
- The Validation drawer always opens at its height after a run; it could open with none, hidden behind the status bar. Details are in `README-RELEASES.md`.

## Version 2.1.1 highlights

Version 2.1.1 makes the window act on what it shows, fixes conversion and command-line defects found in a double review, and improves keyboard and contrast accessibility.

- `Validate`, `Save`, `Save as`, `Convert` and `Visualize from XML` act on the selected tab, the invoice or a result tab, and each tab keeps its own validation result. Undo never brings back another invoice's XML.
- An open Peppol lookup re-judges "This invoice" when another invoice is opened or edited, and an invoice with an empty Seller or Buyer `EndpointID` opens again.
- UBL to CII keeps a zero invoice VAT total; the CLI never replaces a file whose name the output only resembles on a Windows code page, and long non-ASCII names no longer hang it.
- Menus, the code lists page, scroll thumbs, the Light XML colours and Dark's disabled buttons meet their contrast and keyboard-focus targets; the theme is called Christmas everywhere, and the Seller or Buyer mark of an open lookup is quieter. Details are in `README-RELEASES.md`.

## Version 2.1.0 highlights

Version 2.1.0 bundles the OpenPeppol eDEC code lists v9.8 and adds a Christmas theme (`Tools` > `Appearance` > `Christmas`, with optional falling snow that follows Windows' animation setting). The XML editor marks the element of a selected finding with a dotted underline, and dialogs keep their whole text at 125 % and 150 % display scaling.

- `Tools` > `Peppol code lists` shows v9.8 (2026-11-26): 351 document types, 106 participant identifier schemes, 126 processes, 5 transport profiles and 2 SPIS use cases. Details are in `README-RELEASES.md`.

## Version 2.0.0 highlights

Version 2.0.0 adds Peppol Directory search to the Peppol lookup.

- The top bar's field is now `Search Peppol`: a participant ID is looked up live as before, and any other text, such as a company name or a VAT number, searches the Production and Test Peppol Directories, with an optional country and `Receives invoices` filter.
- Every result shows the country, the published name, the participant ID, whether it lists a Peppol BIS Billing invoice and its document type count. The results say they come from the Directory, which can lag behind the SMP; a click looks the participant up live, with a link back to the results.
- A participant ID registered on neither network offers a Directory search for its value, and a Seller or Buyer without a usable participant ID offers `Search Directory`, which puts its name in the field without sending anything.
- The lookup panel separates by surfaces instead of outlines (a tonal field, filter chips, a segmented Production/Test control, Directory results and Document types without rules), every copy button in it confirms with a check mark and a `Copied` note, and the top bar's search field shows a thin amber edge while focused.
- A Directory search sends only the typed text and its filters, to directory.peppol.eu and test-directory.peppol.eu. Details are in `README-RELEASES.md`.

## Version 1.9.15 highlights

Version 1.9.15 fixes the Peppol lookup of the Microsoft Store app and polishes its Windows integration.

- In the Microsoft Store app, a Peppol lookup could fail at once with "DNS technical failure … network error" on some PCs; it now works there as in the installer and the JAR.
- The Store app's icon no longer sits on a coloured square on the taskbar and in Start, and the app is listed under Open with for `.pdf` and `.xml` files.
- About describes the app as it is today, including how it was made with OpenAI Codex and Claude.
- Details are in `README-RELEASES.md`.

## Version 1.9.14 highlights

Version 1.9.14 sharpens the zones of the main window and gives the Dark theme a new palette.

- The Document card, the Validation drawer and the Peppol lookup carry a quiet grey outline, so the white sheets read apart on the pale ground; the gaps between the zones are 8px instead of 12px.
- The Peppol lookup's query sits on the panel's own background, without the grey box behind it.
- Dark uses the One Dark Pro palette, with its own XML colours (red tags, orange attribute names, green values); the Peppol lookup's buttons are One Dark blue.
- On a narrow Overview (a laptop at 150%), the ring of the Seller or Buyer being looked up is no longer cut off at its right edge.
- Details are in `README-RELEASES.md`.

## Version 1.9.13 highlights

Version 1.9.13 gives the four zones of the main window their own look, by surface rather than lines.

- The window lies on a pale blue-grey ground. The Overview has no card and sits on it like a sidebar; the Document card, the Validation drawer and the Peppol lookup are white sheets with larger rounded corners.
- The Validation drawer's header is tinted with the verdict (light red, yellow or green) and carries a round verdict pill; the count chips are round.
- The Peppol lookup's query is one soft rounded box, Production and Test are tonal tiles, `Close` is an X icon, and the privacy line is now a shield at the end of the identifier field whose tooltip says what a lookup sends.
- Details are in `README-RELEASES.md`.

## Version 1.9.12 highlights

Version 1.9.12 polishes the Peppol lookup and the layout around it.

- The lookup results keep their scroll bar's room, so opening a document type no longer moves every line. The lookup is a white card beside the Overview and the Document card, with one result line (`9930:… · checked 15:25 in Production and Test`) and a magnifier on `Look up`.
- `Not registered` is grey, not a warning; `Close` on the lookup, About and code lists is a neutral outline button; a document type shows its process count only from two processes on.
- The validation line reads `Failed · 2 errors · 1 warning` or `Passed with warnings · 5 warnings`, and a line short of room ends in `…` with the whole of it in the tooltip.
- The Overview and the lookup keep their share of the window at every size (18.75% and 31.25%), the Overview is denser, the XML editor's lines are 20px tall as designed, and the document row and status bar are slimmer.
- The Overview labels the party's electronic address `Endpoint ID` (tooltip: BT-34 or BT-49), and its rows no longer keep blank lines after Maximize or under a value that just fits.
- Details are in `README-RELEASES.md`.

## Version 1.9.11 highlights

Version 1.9.11 fixes a crash of the Windows app in `Tools > Peppol code lists` and names the country next to its code.

- Selecting participant identifier scheme 0246 (the German `DE:GEBA` scheme, whose text holds an accented letter written as base letter plus combining mark) closed the Windows app. The native window was missing a registration for the text-layout call that such characters need. The jar was not affected. The native desktop now also registers the other window classes that Windows calls back into, so a screen reader reading a text field no longer throws.
- The Country filter lists `DE - Germany` instead of `DE`; the details card names the country too and searching for a country name finds its entries.

## Version 1.9.10 highlights

Version 1.9.10 adds the license files and fixes three small things in the window.

- This version introduced bundled license files and a license page in Setup.
- PDF pages sit in the middle of the Document card, whether or not the scroll bar is showing.
- The selected document tab no longer shows a hand cursor or a hover wash.
- `About`, `Peppol code lists` and the Peppol lookup share one red `Close` button, in Light, Dark and High Contrast.
- Details are in `README-RELEASES.md`.

## Version 1.9.9 highlights

Version 1.9.9 adds an optional Dark theme and Replace in the XML editor, and fixes clipboard use in the XML editor, a leftover outline after a click and the Validation panel after a save.

- `Tools > Appearance` and a sun or moon button in the top bar switch between Light and Dark at once; the choice is remembered, PDF pages keep their white paper and Windows High Contrast wins while it is on.
- `Ctrl+H` adds a Replace field to the XML find bar: `Replace` and `Replace all` (one undo step).
- Ctrl+C, Ctrl+X and Ctrl+V in the XML editor use plain text only.
- The Save dialog offers `Save changes` and `Cancel`; a copy is `File > Save as`. After a save, the Validation panel keeps its findings clickable.
- Details are in `README-RELEASES.md`.

## Version 1.9.8 highlights

Version 1.9.8 is a design-review release: a calmer layout, one icon family, lighter type and the removal of a real company's identifier from examples.

- Examples and hints use the dummy participant `0225:123456789`; the window title names the app; the top menus take a mid amber; tooltips wrap and stay inside the window.
- One outline icon family in three sizes, scrollbars that show on hover, cards without inner lines and a 12px gutter; badges, status text and labels are regular weight.
- The finding card over the XML is a cool-grey card with a severity bar and a two-size type scale; `Validate` is a pale amber face; the Overview's `Peppol lookup` is a text button in the link blue.
- Details are in `README-RELEASES.md`.

## Version 1.9.7 highlights

Version 1.9.7 is a maintenance release: a conversion fix, faster opening and scrolling, security and privacy hardening, newer rule sets and libraries, and removal of dead code.

- CII to UBL no longer removes party and delivery-location identifiers from invoices that are not French; the France CTC clean-up runs only for a French invoice.
- Opening a Factur-X PDF inspects and extracts it once instead of twice, and scrolling a large PDF no longer renders every page it passes.
- A huge compressed PDF attachment can no longer exhaust memory, the Peppol lookup text states the certificate-revocation downloads, and external links open only over https.
- The Helger rule sets, Kaltblut 1.0.0 and the Schematron libraries are newer; Peppol BIS Billing 3.1.0 is selectable, while Auto keeps the version in force until 2027-02-22.
- Details are in `README-RELEASES.md`.

## Version 1.9.6 highlights

Version 1.9.6 fixes the Peppol lookup of the Windows app.

- A participant whose SMP gives its endpoints an activation date, for example an SMP of Generix, showed `Registered, but some Billing metadata could not be verified` and no endpoint in the installed app; the lookup now shows its endpoints, as the universal JAR did.
- Details are in `README-RELEASES.md`.

## Version 1.9.5 highlights

Version 1.9.5 adds two tools, lets you validate with an older version of the detected rules, and fixes the hang of the Windows app in `Visualize from XML`.

- `Tools` > `Save anonymized copy` writes a shareable copy of the open invoice with names, addresses, identifiers and references replaced; a Factur-X copy gets a new page drawn from the anonymized XML.
- `Tools` > `Peppol code lists` opens the bundled OpenPeppol eDEC code lists v9.7, offline.
- After an `Auto` run, the drawer's `Rule set` list validates again with an older version of the detected rules; the CLI takes `validate <invoice> --rule-set-version <version>`.
- `Visualize from XML` no longer hangs the Windows app on an invoice with a bank account.
- Fixes from the release-candidate testing: invoices with Vietnamese or other non-Latin letters in their path open from Explorer; `Auto` uses EN 16931 1.3.17; no worker copy of an invoice is left behind; `Save anyway` of malformed XML reports the save; `Save as` of a converted XML or a rendering never writes over a file open in the app; a command chosen while the app is busy says why nothing happened; the CLI's JSON is ASCII-only, the CLI finds paths whose letters the Windows code page lost and has `--version`.
- Details are in `README-RELEASES.md`.

## Version 1.9.4 highlights

Version 1.9.4 redraws `Visualize from XML`.

- `Visualize from XML` uses phlox with a compact layout of the app's own: seller and invoice number side by side, buyer, delivery and references in one row, one table row per invoice line, VAT breakdown and payment beside the totals, English labels and dates like `19 Aug 2025`. A typical French Factur-X invoice fits on one page instead of three.
- The `France CTC` rule set runs only the latest France CTC release; the `FR CTC 1.3.1` set is gone.
- The XML tab's `Format XML` and `Copy XML` are quiet `Pretty print` and `Copy` buttons.
- Details are in `README-RELEASES.md`.

## Version 1.9.3 highlights

Version 1.9.3 gives the invoice more room, above all on a 1920×1080 screen, and makes a warning look like a warning. The core, the CLI and the validation rules are unchanged.

- The XML tab's `Format XML`, `Copy XML`, Find and text size share the Document card's tab row instead of a row of their own; the gaps between the cards are smaller.
- The validation drawer opens just tall enough for its findings (one finding: about half its former height). It still never opens or closes by itself.
- The Peppol lookup takes about a third of the window and no longer nests its details in a second framed card, so long document-type names fit.
- Warnings are yellow instead of orange. The finding card is light red for an error and light yellow for a warning, and a ghost line or `Missing` tag that only warnings point at is yellow, not red.
- Details are in `README-RELEASES.md`.

## Version 1.9.2 highlights

Version 1.9.2 fixes the Peppol lookup's `Document types` names: a document type in the Peppol code list shows its official peppol-commons name, as the Peppol Directory does (for example `XRechnung UBL Invoice V3.0` instead of `UBL Invoice — EN 16931 · EN 16931 compliant`), and any other one is named after its own specification. The row tooltip adds the full identifier. Details are in `README-RELEASES.md`.

## Version 1.9.1 highlights

Version 1.9.1 refines the 1.9.0 window; the core, the CLI and the validation rules are unchanged.

- `Original PDF` and `Visualize from XML` scroll through every page in one column, rendering only the pages near the view; the page indicator follows the scroll.
- The Document card's toolbar and the XML toolbar stay on one row and fold their least-used controls into a `⋯` menu when the card narrows.
- `About Peppol-utils` is a page under the top bar instead of a dialog.
- The validation panel is white and set apart by hairlines; the finding card over the XML is a light grey card. The Peppol lookup uses neutral greys, and Production and Test are compact one-line cards.
- `No invoice open` is a centred white card.
- Details are in `README-RELEASES.md`.

## Version 1.9.0 highlights

The 1.9.0 window has three columns and no top Invoice/XML tabs. A document row above them shows the opened file (icon and name), its format badge (the Overview's `Profile` value), `Saved` or `Unsaved`, and `Convert` and `Validate` at the right. Each converted output (Converted CII or UBL) is a tab in that row after the file, with a dot while unsaved and a close button. The `Overview` (about 20-22% of the width, 240-320px) is the first column; the `Document` card is the second and has its own tabs, `Original PDF` (Factur-X only), `XML` and `Visualize from XML`; the Peppol lookup is the third column (about 30%). A window narrower than about 1100px puts the lookup in the Document card's place, as in 1.8. Validation rules, conversions, saving, the worker and the CLI are unchanged. Details are in `README-RELEASES.md`.

- The window has a top bar with `File`, `Tools` and `About` menus, a document row (file tab, one tab per generated output, format badge, Saved/Unsaved, `Convert` and `Validate`), three columns (Overview, Document card with `Original PDF`, `XML` and `Visualize from XML` tabs, Peppol lookup) and a validation drawer that is one table. Selecting a finding opens a card under its line in the XML.
- The Production and Test options of the Peppol lookup are two equal cards.
- Built with JDK 25.0.5.1 (HotSpot Base64 decoder fix, CVE-2026-114938), GraalVM CE 25.0.5.0.3 and JavaFX 25.0.5.1. Universal-JAR users should run it on JDK 25.0.5.1 or newer.

## Version 1.8.2 highlights

1.8.2 refreshed the desktop window. Validation rules, conversions, saving, the worker and the CLI are unchanged.

- The top bar's `Menu` button is now `File`; the validation drawer shows two-line findings with count chips, an `All sets` list and a `⋯` menu; Peppol lookup tabs are underlined.
- The XML editor has a new colour palette and Cascadia Mono 13px (Consolas when it is not installed).
- A finding about a missing business term (`BT-27`) shows a ghost line in the XML editor, with the parent element's scope bar, from an Apache-2.0 EN 16931 BT path table; selecting the finding opens its card under the line where the element belongs.
- `END_USER_GUIDE.md` is rewritten as a short guide with screenshots in `docs/images/` (it is also published as `readme.md` in `Duclevn/Peppol-utils-release`).
- Details are in `README-RELEASES.md`.

## Version 1.8.1 highlights

Version 1.8.1 is a maintenance release. Right-click a `.pdf` or `.xml` invoice in Windows, choose `Open with` > `Peppol-utils`, and the invoice now opens directly (the file passed on the command line was ignored before). Dependencies were upgraded within their major lines: Bouncy Castle 1.87, Jackson 2.23.0, Rhino 1.9.2, Kaltblut 0.9.7, DDD 0.9.4, en16931-cii2ubl 4.0.3, Peppol commons 13.2.3, phive-rules 4.7.0 (with phive 12.3.0), ph-commons 12.7.1 and ph-schematron 10.3.3. Saxon 12, ph-schematron 10 and the legacy ph-commons 11 pin stay on their major lines.

## Version 1.8.0 highlights

Version 1.8.0 reorganises the desktop window around one `Invoice` tab and ships the 1.7.2 polish, which was not published on its own. Validation rules, conversions, saving, the worker and the CLI are unchanged.

- The tabs are `Invoice` (an `Overview` card with the invoice, amounts, Seller, Buyer and format sections, beside a `Document` card with `Original PDF` / `Visualize from XML`) and `XML`.
- Seller and Buyer each have a `Peppol lookup` button; the lookup opens as a third column in a wide window, in place of the Document card otherwise.
- `About` gains a `Dependencies` tab generated at build time; the rendering's `Render again` and `Save PDF as` sit in a `More document actions` menu.
- The 1.7.2 polish: cooler surfaces, a verdict-tinted validation band, icons on the main actions, `Auto` as the on-screen name of the `Default` rule set, one dialog template, and flat Peppol details.
- Details are in `README-RELEASES.md`.

## Version 1.7.1 highlights

Version 1.7.1 polishes the 1.7.0 desktop window. Validation rules, conversions, saving, the worker and the CLI are unchanged.

- The validation drawer is one flat line (verdict, rule set, time, filters, `Copy report`); `Validate` is one flat button naming its rule set.
- `Overview` returns to the 1.6.x layout (Seller and Buyer rows in the invoice card, no `Checks` card).
- The top bar is plain text, and the Peppol lookup opens as a side panel beside the invoice instead of a page over it.
- Details are in `README-RELEASES.md`; the 1.7.0 items below describe the window it started from.

## Version 1.7.0 highlights

Version 1.7.0 redesigns the desktop window. Validation rules, conversions, saving, the worker and the CLI are unchanged from 1.6.2. It also ships the smaller native Windows app prepared as 1.6.3, which was not published on its own (see below).

- A top bar replaces the left sidebar: plain-text `File`, `Tools` and `About` menus, the invoice's profile and saved state, and a Peppol participant field (`Ctrl+L`, Enter starts the lookup).
- `Validate` is a split button whose arrow picks the rule set and validates right away; `Convert` is a menu (`UBL to CII`, `CII to UBL`). The `Conversion` tab is gone.
- The tabs are `Overview` (with Seller and Buyer tiles and a `Checks` card), `Document` (PDF, Rendered from XML, Side by side) and `XML`.
- The validation results live in a bottom drawer that never opens by itself. The findings table has a `Line` column, and the XML gutter marks the lines of the last explicit run (dimmed as out of date after an edit).
- Pre-save validation still uses the `Default` rule set whatever rule set was chosen for `Validate`.
- `tools/native-desktop/ui-flows.ps1` follows the new window; the native window metadata was regenerated for it.

## Also in 1.7.0: the 1.6.3 changes

Version 1.6.3 was prepared but not published; its changes ship in 1.7.0. They make the Windows app much smaller and lighter, with the same validation rules, conversions and CLI commands as 1.6.2.

- The Windows installer ships the desktop as one native program, `Peppol-utils.exe`, which is both the window and its own worker. There is no Java runtime or JAR in the installed app any more. The setup program is 52.9 MB instead of 91.1 MB, the installed folder 288 MB instead of about 593 MB, and the window appears in about 0.3 s instead of 1.0 s.
- The installed app has no JVM fallback: if its native worker cannot start, the message points to reinstalling or to the universal JAR. The universal JAR keeps the JVM worker.
- The window keeps less free memory and releases it when idle: about 105 to 108 MB of private working set once settled after a measured workflow.
- A Peppol check no longer triggers a Windows Firewall prompt: the DNS query goes over TCP first, and UDP only after a technical failure.
- The native PDF preview renders pages with raster, JPEG or ICC-profile images.
- In the native build, a finding's technical details and a Peppol document type no longer stay blank when opened, and the window also renders with the software pipeline when Direct3D is unavailable.
- The XML editor has a lighter design (Consolas text, shared toolbar, compact find bar, text-size stepper) and cheaper edits.

## Version 1.6.2 highlights

Version 1.6.2 fixes two problems in the desktop app. It has the same features as 1.6.1, and the native worker is unchanged.

- Saving the invoice no longer closes the generated or converted XML tabs you have open. Before, a successful save removed them without asking, so edits you had not saved in a tab such as `Converted UBL XML` could be lost.
- A PDF whose page is declared far larger than any real page no longer makes the preview draw a huge image. The preview now stays within its pixel limit however large the page is.

## Version 1.6.1 highlights

Version 1.6.1 fixes problems that the native worker had on some inputs and machines. It has the same features as 1.6.0.

- Visualizing an invoice that contains characters no bundled font covers (for example Japanese or Arabic text in a party name) no longer fails in the installed app.
- Converting a UBL credit note works in the installed app.
- A Windows profile or folder name with characters outside the system code page (for example Vietnamese letters) no longer stops the helper process.
- A helper that ends without a result is reported with its exit code and Java error class.
- The internal-error message names only the Java error class, never text from your invoice.
- `NativeWorkerEquivalenceTest` now compares both workers on about 175 scenarios, including credit notes and text that no bundled font covers.

## Version 1.6.0 highlights

Version 1.6.0 makes the Windows installer run every worker operation in a GraalVM native-image build of the worker. In a 16-operation benchmark on Windows, the offline operations took 6.2 s instead of 23.3 s in total, and the largest worker peak fell from 386 MB to 282 MB.

- `NativeWorkerEquivalenceTest` requires identical findings from both workers on about 175 scenarios, plus local fixtures and TEST-network lookups.
- The installer grows from 49.1 MB to 91.1 MB, and the installed application from about 350 MB to 586 MB. The universal JAR still uses the JVM worker and is unchanged in size.
- Trim a worker report that exceeds the 8 MiB response limit or 20,000 findings, instead of failing the operation. Fatal errors and errors are kept first; a `WORKER-REPORT-TRIMMED` notice counts what was omitted and keeps the strict-save blocking decision.
- Report XML that the visualizer cannot render with a stable message.
- When signing is configured, the installer build also signs the launchers and the native worker. `KEEP_APP_IMAGE_DIR` keeps the application image for smoke tests.
- Validation rules, conversion mappings and the CLI commands are unchanged from 1.5.0.

## Retained 1.5.0 highlights

1.5.0 was a performance release. In a measured open, visualize, validate and Peppol-check workflow on a standalone XML invoice, the desktop window process settles at about 217 MB of private working set instead of about 317 MB in 1.4.1.

- Run the desktop window JVM on the C1 JIT compiler only (`-XX:TieredStopAtLevel=1`). Validation, conversion and visualization workers keep the default tiered compiler; the Windows app image gains a `Peppol-utils-worker` launcher for them.
- Run explicit Peppol lookups in a one-shot worker process, so the SMP, DNS, HTTP and XML-signature stacks no longer stay loaded in the window. Every lookup is now live: the 15-minute result cache is removed, so each check queries the network again.
- Fetch Peppol Business Cards with Apache HttpClient 5 instead of `java.net.http`.
- Parse a standalone XML invoice once on open for both the summary and the editor, and label its VESID from a build-generated `ves-catalog.tsv` instead of building the phive validation registry in the window process. New core API: `FacturxService.openXmlWithAnalysis(Path)` and the `OpenedXmlInvoice` record.
- Validate a standalone XML save once, in a worker: the pre-save report is reused only for identical bytes through the new `XmlSaveValidator` and `FacturxService.overwriteXml(target, xml, options, validator)`. Strict-save blocking is unchanged, and PDF saves are unchanged.
- Keep a PDF or visualization page preview only while its tab is shown, render pages within a 4-megapixel budget without overscan, and release the page image from the JavaFX renderer when its tab is hidden.
- Validation rules, conversion mappings and the CLI commands are unchanged from 1.4.1.

## Retained 1.4.1 highlights

- Fix Peppol lookups in the Windows installer: the 1.4.0 private runtime left out `jdk.naming.dns`, so every lookup failed with a network error. The installer build now lists the runtime's service modules and fails if one is missing.
- Shrink the Windows installer from about 96 MB to 49 MB. Its private runtime keeps only the modules the app uses, and its copy of the JAR is stored uncompressed so the installer's solid LZMA2 compression can work across files; the installed app takes about 360 MB on disk.
- Leave the superseded phive rule versions that validation never selects out of the desktop JAR, which shrinks the ProGuard universal JAR from 75.5 MB to 71.8 MB. Validation results are unchanged.
- Validation rules, conversion mappings, the CLI commands and the desktop workflow are unchanged from 1.4.0.

## Retained 1.4.0 highlights

- Move the toolchain to JDK 25 and JavaFX 25.0.4 (1.9.0 uses 25.0.5.1). The universal desktop JAR now needs a Java 25 runtime; the core and CLI still compile for Java 21, and the Windows installer bundles a private Java 25 runtime.
- Process the release artifacts with ProGuard 7.10.0 (with `proguard-core` 9.4.0 pinned), and build the Windows setup as a 64-bit x64-only installer with Inno Setup 7.1.0.
- Show the Conversion actions as cards in `Convert syntax` and `Generate a document` groups, each with its format route and a written reason when it is unavailable.
- Keep one amber rail command at a time (`Open invoice` until an invoice is open, then `Validate`), underline the selected workbench tab, give the Peppol detail tabs an underline and count badges, and use a four-size Segoe UI type scale.
- Drop a rule-ID prefix that repeats the Rule column from finding descriptions, hide the Set column for single-set reports, and place the profile selector directly under the Validation heading.
- Validation rules, conversion mappings and the CLI commands are unchanged from 1.3.1.

## Retained 1.3.1 highlights

- Fix `Visualize` and `XML to PDF` failing until the `Visualize invoice` tab had been opened, and report unexpected failures in plain words.
- Mark converted XML `Unsaved` until saved, guard it on exit and when opening another invoice, and make the status pill follow the selected tab.
- Start on a `No invoice open` screen, keep the status bar from describing stopped or cancelled work, give validation findings the space under the verdict, and wrap the XML find bar instead of truncating it.
- Never restore an incomplete backup over the original invoice, give `Save as` the same backup-and-restore as in-place saves, and read the UBL grand total from `TaxInclusiveAmount`.
- Use one hardened XML serializer configuration everywhere, bound XML file reads, and keep the interrupt flag when a Business Card read is cancelled.
- Validation rules, conversion mappings and bundled libraries were unchanged from 1.3.0.

## Retained 1.3.0 highlights

- Collapse the left sidebar to icons in a narrow window or at a large interface zoom, and show focus outlines only while working from the keyboard.
- Switch tabs with `Ctrl+Tab` from any field or value and open the find bar with `Ctrl+F` from the tab strip or sidebar.
- Announce finished Peppol checks and lookups in the status bar for screen readers, read lookup spinners by name, and keep prompt and selection text above the contrast minimums.
- Update the Peppol card in place and compute the first XML syntax highlight off the JavaFX thread, so large invoices no longer freeze the window on open.
- The core API, CLI, validation and conversion behaviour, and bundled libraries are unchanged from 1.2.0.

## Retained 1.2.0 highlights

- Make validation results truthful: a validator that cannot run shows a distinct `could not run` state with `Retry`, a profile change marks the report out of date, and findings sort blocking-first with severity and validation-set filters, a finding card in the XML editor, `Copy finding` and `Copy report`.
- Add keyboard shortcuts, persisted interface zoom (`Ctrl+=` / `Ctrl+-` / `Ctrl+0`, 80% to 160%), `Cancel`/`Esc` for worker-backed operations, and dialogs that never default `Enter` to a choice that can lose work.
- Meet 3:1 control and 4.5:1 text contrast, mark every selection without relying on colour, follow Windows High Contrast, and expose the XML editors and read-only values to screen readers.
- Fit the Validation tab to narrow windows and large zoom levels, move Format XML and generated-document highlighting off the JavaFX thread, and build each Peppol document type's details when it is first expanded.
- The core API, CLI, validation and conversion behaviour, and bundled libraries are unchanged from 1.1.0.

## Retained 1.1.0 highlights

- Upgrade the Helger phive rules (4.6.3), DDD, peppol-commons, Mustangproject, and EN 16931 converter dependencies. Validation resolves Factur-X (1.0.9-2), ZUGFeRD, France CTC (1.4-04), Flux 1 (1.1), and Flux 10 (1.1) rule sets from the highest version registered in the bundled phive rules instead of hard-coded versions.
- Validate Factur-X BASIC WL, EN 16931, and EXTENDED documents under `France CTC` with the dedicated `fr.ctc:facturx-*` rule sets.
- CII-to-UBL conversion uses the `en16931-cii2ubl` 4.x UBL 2.1 converter.

## Retained 1.0.0 highlights

- Decompose the internal `FacturxService` implementation into focused collaborators while retaining the public facade, compatible `com.facturxutils` API, validation and save guarantees, and supported invoice workflows. This is an internal maintainability refactor with no intentional behavior change.

- Save a Factur-X PDF with well-formed XML even when the XML has schema, profile, or business-rule findings after an explicit `Save anyway` choice. The PDF/XML container and PDF/A checks remain mandatory.
- Show complete validation and save-failure details in resizable, scrollable dialogs, including rule IDs, locations, artefacts, failed tests, and validator roles.
- Repair supported Factur-X container defects while re-embedding edited XML: rebuild XMP/output-intent metadata, remove stale Factur-X attachment references, remove only empty AcroForms, and embed safe Standard-14 Helvetica/Times-family font substitutions, including nested form resources.
- Retain the 0.8.0 low-resource foundation and its local worker-process and bounded PDF-rendering improvements.

- Lower idle and workload memory through bounded desktop JVM settings and deferred workbench panels.
- Validation, conversion, and XML-to-PDF visualization run in short-lived local worker processes, so their heavy rule engines can return memory to the operating system as soon as an operation finishes.
- Smoother startup and PDF navigation through a non-maximized initial window, viewport-sized PDF rendering, a six-million-pixel page budget, and zero-copy JavaFX pixel buffers.
- Single-parse interactive XML analysis and a large-document highlighting limit keep editor refresh responsive on low-memory computers.

- The Peppol-utils product/release name while retaining compatible `com.facturxutils` APIs and the existing module directories.
- Inspect and edit embedded Factur-X XML or standalone CII/UBL XML with formatting and search.
- Preview every page of an invoice PDF and generate a readable PDF visualization from XML.
- Validate hybrid PDFs with Kaltblut/veraPDF and invoice XML with DDD/phive, including two-layer France CTC validation and automatic Flux 1/Flux 10 routing through `phive-rules-france`.
- Review actionable validation findings grouped by user-facing validation set, with compliance context and expandable engine details.
- Convert UBL to CII, CII to UBL, or either to a Factur-X PDF (pages drawn from the CII XML it carries) from the `Convert` menu.
- Check seller and buyer Peppol participants independently in Production and Test, compare the invoice document type with SMP registrations (including the standard Peppol Wildcard Scheme), evaluate the requested process and advertised active endpoint metadata separately, and show optional SMP Business Card details. An active metadata row is not an AS4 reachability or delivery guarantee.
- A recognized Factur-X hybrid PDF uses the French `pdf+xml` transport type only with explicit France CTC buyer routing (`schemeID=0225`); otherwise its PDF transport type remains unresolved and the embedded CII type is never used as a fallback. Standalone XML carries its DDD process into the comparison, and a process URN outside the matched DTI's exact allowed set is rejected; a BT-23 that is not a process URN (a French business process code such as `S1`) leaves the process unresolved, with the advertised processes listed.
- Make a test invoice or credit note for eight countries with `File` > `New test invoice (beta)` (Peppol BIS, XRechnung, Factur-X/ZUGFeRD and France CTC formats, with discounts and charges). It is saved, opened and validated.
- From the start screen, open an invoice, make a test invoice, look up a participant, browse Peppol code lists or search all commands. Recent files lists the last three invoices opened or saved on this computer and accesses a file only when selected.
- Look up any explicitly entered ISO 6523 Peppol participant from the desktop utility.
- Review generated documents in dedicated editable tabs, with unvalidated Save as for QC exports.

See [README-RELEASES.md](README-RELEASES.md) for the release overview and [END_USER_GUIDE.md](END_USER_GUIDE.md) for step-by-step usage.

Dependency audit output and the suppression review process are documented in
[docs/DEPENDENCY_AUDIT.md](docs/DEPENDENCY_AUDIT.md).

</details>

## Privacy and save behavior

Invoice opening, editing, validation, conversion, visualization, and saving are local. Network access occurs only when a user explicitly starts a Peppol lookup, a Peppol Directory search or `About` > `Check for updates`. A lookup sends the participant ID; a Directory search sends the typed text and its filters (country, Billing invoice) to directory.peppol.eu and test-directory.peppol.eu; a check for updates sends one request without parameters to github.com. Nothing else from the open invoice is sent.

Saving can overwrite the opened invoice and does not create a backup. PDF changes are staged, the edited XML is validated, and Mustangproject's `ZUGFeRDExporterFromA3` re-embeds the XML. The staged PDF is then checked by Kaltblut BR-HYBRID/XMP and veraPDF PDF/A-3 validation before replacement; malformed or unreadable embedded XML, missing attachments, and PDF/container safety findings remain blocking. If the user chooses `Save anyway`, XML schema/profile/business-rule findings may remain, but the hybrid container and PDF/A checks still have to pass. Before the sanitized Mustang retry, PDFBox may remove only the Factur-X attachment references, an empty AcroForm with no widget annotations, and unembedded Standard-14 Helvetica/Times-family fonts; it preserves unrelated name trees and associated files. A supported font substitution retains widths and an existing ToUnicode map where possible, but may normalize a non-PDF/A source encoding to WinAnsi; final validation remains authoritative for PDF/A-3U Unicode requirements. Non-empty forms, widgets, signature fields, arbitrary fonts, and fonts that cannot be mapped remain untouched and are still enforced by final validation. The standalone XML `ALLOW_INVALID_XML` API retains its explicit low-level behavior for writing invalid XML. The desktop shows the complete validation details in a resizable, scrollable dialog. The validation drawer's `⋯` menu also offers `Repair PDF container`, an explicit repair that preserves the embedded XML and creates a validated repaired copy without overwriting the original. Make a copy before editing production or customer invoices.

## Requirements

- JDK 25.0.5.1 or newer within 25 to build, test, package, and run the application. The core and CLI modules still compile for Java 21; the desktop compiles for Java 25 because JavaFX 27 requires Java 25. Do not switch to another JDK until a ProGuard build with it is verified.
- The Maven wrapper included in this repository.
- Only for the native desktop, the native worker, and the Windows installer: GraalVM Community 25.0.5.0.3 (`GRAALVM_HOME`) and, on Windows, the Visual Studio C++ build tools with the Windows SDK.

On macOS and Linux, replace `.\mvnw.cmd` with `./mvnw` in the commands below.

## Desktop application

Build the platform-specific runnable JAR:

```powershell
.\mvnw.cmd -pl facturx-desktop -am package
java -jar facturx-desktop\target\fakt-utils-2.4.5.jar
```

The shaded JAR contains the application and its runtime libraries. JavaFX native files are platform-specific, so distribute it to users on the same operating-system/CPU family used for the build.

Build a universal JAR for Windows x64, Linux x64/ARM64, and macOS on Apple Silicon:

```powershell
.\mvnw.cmd -pl facturx-desktop -am package -Puniversal
java -jar facturx-desktop\target\fakt-utils-2.4.5-universal.jar
```

Run the desktop directly from source during development:

```powershell
.\mvnw.cmd -pl facturx-desktop -am compile exec:java
```

Build the ProGuard universal release artifact with JDK 25:

```powershell
$env:NO_PAUSE = "1"
.\build-desktop-proguard.cmd
```

The script performs a clean universal build, resolves the project version from Maven, moves the final release JAR into `build\fakt-utils-<version>.jar`, creates verified `.sha256` and `.build.json` sidecars, and cleans Maven output again. The resulting JAR supports Windows x64, Linux x64/ARM64, and macOS on Apple Silicon. ProGuard removes unused code and keeps readable names and line numbers. Before cleanup, the wrapper archives the ProGuard seed file in the per-user `%LOCALAPPDATA%\Peppol-utils\proguard-diagnostics` directory by default. Set `PROGUARD_DIAGNOSTICS_DIR` to override that private location; it must be outside the repository. See [PROGUARD_PRODUCTION_BUILD.md](PROGUARD_PRODUCTION_BUILD.md) for the shrinking rules and build variants.

### Native desktop (Windows installer)

The Windows installer ships one GraalVM native-image executable, `Fakt-utils.exe`, that is both the JavaFX window and the invoice worker: `NativeDesktopMain` runs the worker for `--job <dir>` and opens the window otherwise. There is no private Java runtime, JAR or separate worker in the installer, and no JVM fallback: if the executable cannot start itself, the desktop says so and points to reinstalling or to the universal JAR. The folder also holds the `javafx\` DLLs (their version must equal the JavaFX version of the build, which the script checks), the JDK shim DLLs, and `cacerts`. Build it from the original shaded JAR:

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-desktop.cmd   # -> facturx-desktop\target\native-desktop\Fakt-utils.exe
```

`NATIVE_DESKTOP_OUT` (and `NATIVE_WORKER_OUT` for the worker) may name another output folder; the script deletes it before a build only when it is the default folder, empty, or holds an earlier build. See [facturx-desktop/native-desktop/README.md](facturx-desktop/native-desktop/README.md) for the layout, the window's reachability metadata and `tools\native-desktop\regenerate-ui-metadata.cmd`, and the UI flow script that smoke-tests the executable. GluonFX is not used because it does not support JavaFX 25.

### Native worker

The desktop runs validation, conversion, visualization, PDF inspection, and Peppol lookups in a one-shot worker process. The universal JAR starts that worker on a JVM. A GraalVM native-image build of the same worker entry point needs a fraction of the JVM worker's start-up time and memory and returns identical results; the Windows installer gets it as part of the native desktop above, and the standalone build serves the worker-only tests, CI, and Linux/macOS. Build it for the current OS and CPU:

```powershell
$env:GRAALVM_HOME = "C:\path\to\graalvm-community-openjdk-25"
$env:NO_PAUSE = "1"
.\build-native-worker.cmd     # -> facturx-desktop\target\native-worker\
```

On Linux and macOS, use `./build-native-worker.sh`; those builds are scripted and have CI jobs, but no Linux or macOS build has been verified yet. The worker is compiled from the original shaded JAR, never from the ProGuard output, and does not change the universal JAR. See [facturx-desktop/native-worker/README.md](facturx-desktop/native-worker/README.md) for the reachability metadata, its regeneration, and the JVM-versus-native equivalence test.

Java archives use the repository's fixed Maven output timestamp so repeated
builds from the same source revision are reproducible. Verify this locally with
`powershell -File tools\verify-reproducible-jars.ps1`; the check performs two
clean JDK 25 reactor packages and compares SHA-256 hashes for every produced
Maven JAR.

Run `tools/release-validation.ps1` locally with approved PDF paths and their SHA-256 digests for optional real-document validation. Keep these files outside Git and public CI.

## CLI

Build and smoke-test the shaded CLI JAR:

```powershell
.\mvnw.cmd -pl facturx-cli -am package
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar --help
```

Commands write JSON results to standard output and JSON errors to standard error; a missing or extra argument is refused the same way, with exit code 2. `--help`
prints the human-readable command reference and `--version` the CLI version; every operational failure returns a nonzero
exit code (2 for a usage error, such as an unknown option, an unregistered `--rule-set-version`, a file that is not `.pdf` or `.xml`, or an `extract` target that is the input PDF; an unexpected `Error` also prints a JSON error and exits with 2). On Windows, Java receives arguments through the ANSI code page, which replaces letters it lacks (`đơn` can
arrive as `don` or `?`); the CLI finds such a path again and refuses, with an `Ambiguous path` error, an argument that can
name more than one existing file.

```powershell
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar inspect invoice.pdf
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar extract invoice.pdf factur-x.xml
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar validate invoice.xml
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar validate invoice.xml --rule-set-version <a version from "ruleSet.versions">
java -jar facturx-cli\target\fakt-utils-cli-2.4.5.jar save invoice.pdf edited.xml
```

## Project structure

- `facturx-core`: invoice parsing, summarization, validation, conversion, Peppol discovery, and safe-save APIs.
- `facturx-desktop`: the programmatic JavaFX desktop app and shaded desktop distribution.
- `facturx-cli`: the shaded command-line application.
- `facturx-desktop/src/main/resources/com/facturxutils/desktop/en16931-bt-paths.json`: the EN 16931 business terms (BT-n) with their English names, their CII and UBL element paths and the child order of the elements on those paths, used for the XML editor's ghost line for a missing element. It is generated at development time by `tools/bt-paths/generate_bt_paths.py` from the three-way EN 16931 field mapping `docs/en16931-2017-syntax.md` of `phax/en16931-cii2ubl` (Apache License 2.0; the commit is recorded in the file) and from the CII D16B and UBL 2.1 XSDs in the `ph-cii-d16b` and `ph-ubl21` jars, which give the child order and against which every path is checked. The mapping's abbreviated names are written out, and the terms that depend on a qualifier (a type code, the charge indicator, an attribute) are left out. Nothing is parsed from an XSD at run time.
- `docs/VALIDATION_ARCHITECTURE.md`: current validator routing and finding model.
- `LICENSE`, `NOTICE` and `legal/THIRD-PARTY-NOTICES.txt` ship with both JARs and Windows packages. See [packaging and notice generation](installer/windows/README.md#license-files).

## Validation model

Default validation securely parses the XML, detects its syntax/profile and VESID, and runs the registered phive rule set. For hybrid PDFs, XMP metadata and the embedded invoice filename preserve the Factur-X/ZUGFeRD container identity even when BT-24 is the generic EN 16931 identifier, so the matching profile rules are selected. Kaltblut validates the complete hybrid container, including BR-HYBRID rules and veraPDF PDF/A conformance; its extractor is used first, with the existing PDFBox reader retained as a compatibility fallback.

The default (`Auto` in the desktop) and `France CTC` profiles route France PPF Flux 1 and Flux 10 directly through the Helger phive rule sets. Flux 1 CII/UBL documents select the highest registered `fr.ctc.flux1:cii-demarrage` version (currently 1.2), `cii-cible`, `ubl-invoice-demarrage/cible`, or `ubl-creditnote-demarrage/cible` from the BT-24/CustomizationID trajectory; the namespace-less Flux 10 `<Report>` format selects the highest registered `fr.ctc.flux10:report` version (currently 1.2). With `France CTC` chosen, other supported CII, UBL Invoice/CreditNote, Factur-X, and CDAR documents run the detected compliance/profile VESID plus the latest matching `fr.ctc` VESID (currently 1.4-04); an older France CTC release that the build packages (1.3.1) can be chosen under `Rule set`. Factur-X BASIC WL, EN 16931, and EXTENDED use the dedicated `fr.ctc:facturx-*` sets when registered; those start with 1.4-04, so an older release chosen for a Factur-X PDF adds the French rules of that release's CII set (EXTENDED-CTC-FR CII for EXTENDED) to today's Factur-X rules. Results inherited from EN 16931 stay in the first layer, while only `BR-FR-Flux2`/`BR-FR-CDV` artefacts appear in the France CTC layers. The desktop labels the France CTC findings `FR CTC`.

All routes preserve severity, validation layer, rule code, message, location, failed test, source, artifact, and validator flag/role when supplied. See [docs/VALIDATION_ARCHITECTURE.md](docs/VALIDATION_ARCHITECTURE.md) for details.

## Tests and CI

Run the complete reactor tests:

```powershell
.\mvnw.cmd clean test
```

Run core tests or a focused class:

```powershell
.\mvnw.cmd -pl facturx-core test
.\mvnw.cmd -pl facturx-core -Dtest=FacturxServiceTest test
```

Optional local Factur-X PDF regression fixtures belong in the ignored
`facturx-core/local-test-fixtures/` directory. The core tests pick up
`official-en16931-sample.pdf` and `official-extended-sample.pdf` there
automatically; use `-Dfacturx.sample.pdf=...` or
`-Dfacturx.extended.sample.pdf=...` for another location. The French-pilot
fallback test remains opt-in through `-Dfacturx.french-pilot.sample.pdf=...`.

Compare a built native worker, or the native desktop executable, with the JVM worker on about 175 scenarios (the client
tests then also run on the native worker):

```powershell
.\mvnw.cmd -pl facturx-desktop -am test "-Dtest=NativeWorker*Test,InvoiceWorkerClientTest" -Dsurefire.failIfNoSpecifiedTests=false `
  "-Dpeppolutils.worker.nativeExecutable=$PWD\facturx-desktop\target\native-desktop\Fakt-utils.exe"
```

Use `...\target\native-worker\peppol-utils-worker.exe` for the standalone worker.

GitHub Actions runs Java 25 tests on Windows and Linux, performs Windows CLI,
desktop, protected-artifact, and embedded-adapter smoke checks, builds the
native worker and runs its equivalence test on Windows and Linux (macOS on
manual dispatch), and runs the
scheduled dependency-review workflow. The dependency workflow publishes a
pinned-plugin dependency tree, CycloneDX SBOM, license inventory, and OWASP
Dependency-Check report; it is a visibility/review control and does not claim
that a particular CVE is present or absent. For a public release the tagged workflow builds, checks and attests the downloads before creating a draft.

## Main libraries

- Kaltblut with veraPDF for Factur-X/ZUGFeRD hybrid PDF extraction and validation.
- Mustangproject for Factur-X re-embedding (`ZUGFeRDExporterFromA3`). Its own visualizer is not used, and Apache FOP, Batik and its visualizer stylesheets and fonts other than Source Sans Pro are left out of the build.
- phlox for `Visualize from XML`: it reads the UBL or CII XML into its EN 16931 model and draws the PDF with the app's own compact layout (`visualization-template.ptpl`), the app's colours (`visualization-theme.json`) and Source Sans Pro. The template replaces phlox's default layout, so a phlox upgrade does not bring layout changes; `XmlVisualizationTemplateTest` loads it with phlox's coverage mode `REJECT`, so a business term it does not show (including one a new phlox version adds) fails the build. The XML is parsed by the hardened parser and read without XSD validation, so an invoice that is still being edited renders; anything but an EN 16931:2026 BT-24 is read as the 2017 syntax. phlox's "Generated by phlox" page stamp is switched off, and About credits phlox instead. Characters outside the Latin, Greek and Cyrillic scripts (Japanese or Arabic, for example) show as `?`.
- Apache PDFBox for PDF attachment fallback handling and JavaFX page rendering.
- phax DDD and phive rules for syntax/profile detection and standards validation, including `phive-rules-france` for France CTC Flux 2/CDAR rules.
- Saxon HE and ph-schematron remain transitive compatibility dependencies where required by the Helger graph; Flux 1 routing itself uses the dependency-supplied phive VESIDs above.
- `en16931-cii2ubl` for CII-to-UBL conversion.
- `en16931-ubl2cii` for UBL Invoice/CreditNote-to-CII conversion.
- `peppol-smp-client` for Peppol SML/SMP discovery.
- ph-redact 1.1.0 (Apache-2.0) for `Tools` > `Save anonymized copy`: only its two XSLT 1.0 stylesheets are used (the Maven dependency excludes all its transitive dependencies), imported by the app's `anonymize-cii.xslt`/`anonymize-ubl.xslt` (which keep the VAT country prefix) and run on Saxon. `XmlAnonymizationSupport` parses with the hardened parser first and refuses a result that still holds an original identity value.
- The OpenPeppol eDEC Code Lists v9.8 (`docs.peppol.eu/edelivery/codelists`), bundled as JSON under `com/facturxutils/desktop/codelists/` for `Tools` > `Peppol code lists`; `CodeListCatalog` reads them offline and checks their version.
- JavaFX and RichTextFX for the desktop interface and XML editor.

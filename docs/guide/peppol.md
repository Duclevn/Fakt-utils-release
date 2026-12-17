# Look up Peppol participants

Check a participant's live registration, search for a company or browse the bundled Peppol code lists.

## Choose the right search

1. Open **Tools** > **Peppol lookup** or press `Ctrl+L` (`Cmd+L` on macOS). Opening the panel sends nothing. You can work without an invoice. To close it, press `Esc` or press the shortcut again.
2. Type in **Name, VAT or participant ID**. Check the button label before submitting. You can also type in **Search Peppol** in the top bar and press `Enter` to submit directly.

| What you enter | Button | What happens when you press `Enter` |
| --- | --- | --- |
| Four-digit scheme, colon and identifier, for example `9930:` followed by the value | **Look up** | Checks the participant live in both **Production** and **Test** |
| Company name, VAT number without the scheme prefix or other text | **Search** | Searches both Peppol Directories |

The full participant form beginning with `iso6523-actorid-upis::` is also recognized. Keep the four-digit scheme and colon. Omitting them can send your text to the Directory instead. See [what goes online](privacy.md).

If the app rejects an ID before lookup, check the scheme in [Participant identifier schemes](#browse-peppol-code-lists) and the required format of its value. A rejected input tells you nothing about registration.

## Start from an invoice

- In **Overview**, choose **Peppol lookup** beside **Buyer** or **Seller** to check that party immediately. The app uses the buyer's electronic address (BT-49) or the seller's (BT-34).
- If no usable ID is available, **Search Directory** can fill in the party name. Review it and press **Search** or `Enter` to send it.
- In **XML**, select text on one line and right-click. For a value without spaces the app can add a four-digit `schemeID` found on the same line. Check the menu text. **Peppol lookup** submits an ID. **Search Peppol Directory for** followed by the selection submits a text search.

## Read a live result

1. Select **Production** or **Test** to inspect that network's answer. Registration and supported documents can differ. Each new **Look up** requests fresh results.
2. Check **Registration** first. **Registered** confirms the identifier on that network. **Not registered** is a negative answer. **Lookup failed** (`LOOKUP_FAILED`) means the check could not establish the result.
3. If registered, check the document and endpoint separately. Registration alone does not establish that the participant can receive this invoice.

| Tab | What to inspect |
| --- | --- |
| **Overview** | **Document type support** shows publication by the service metadata publisher (SMP). **Process / endpoint** reports the match to an active AS4 v2 endpoint. **Checked** gives the time. |
| **Document types** | Browse published types and expand one for its identifier, processes and endpoint details. **This invoice** marks a match to the open document. |
| **SMP & AP** | Inspect discovery information, the SMP address, **Access Point** details and the **SMP signing certificate** when available. |
| **Business Card** | Read optional published company information. Missing details do not cancel a registration. |

The check looks for active Billing Invoice endpoint metadata. A business process (BT-23) identifies a transport process only when it is a process URN. For example, the French code `S1` leaves the transport process unresolved. Missing or unavailable endpoint metadata can also leave support uncertain.

## Search the Directory

1. Enter up to 200 characters of search text. For a broad search leave **All countries** selected and **Billing invoice** unchecked.
2. Choose a country to narrow the results. **Billing invoice** restricts matches to participants listing the Peppol BIS Billing 3.0 UBL invoice.
3. Press **Search**. Switch between **Production** and **Test** to read the results. Changing filters reruns the displayed search if the text still matches. New or prefilled text waits for submission.
4. Use the button below the list to request more results. Pages contain up to 20 entries. The Directory serves at most 1,000 results per query.
5. Open a match to check its ID live on both networks. Use the link above the lookup result to return to the Directory results.

The Directory can lag behind the SMP. Some participants publish no Directory entry. If a search returns no matches, widen the filters or look up the exact ID.

| Directory status | Next step |
| --- | --- |
| **Asked to wait** (`RATE_LIMITED`) | The service returned HTTP 429. Follow the wait advice before searching again. |
| **Search failed** (`FAILED`) | The search could not complete. Try again later. Treat this separately from a successful search with zero matches. |

## Browse Peppol code lists

1. Choose **Tools** > **Peppol code lists**. The bundled OpenPeppol eDEC lists are version 9.8 and work offline.
2. Choose **Document types**, **Participant identifier schemes**, **Processes**, **Transport profiles** or **SPIS use cases**.
3. Type a code or keywords. Every search word must occur in a column or detail. Use the state filter to narrow the list.
4. Select an entry to inspect its details and copy a value. Follow the links between related entries, such as a document type and its processes.

For a quick local search, type `#` and your query in the [command palette](keyboard-and-appearance.md#find-a-command).

[Back to the guide](README.md)

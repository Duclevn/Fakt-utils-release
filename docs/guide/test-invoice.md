# Create a test invoice

Generate a local invoice or credit note with fictional companies, editable lines and live totals.

## Set up the document

1. Choose **File** > **New test invoice (beta)** or press `Ctrl+N` (`Cmd+N` on macOS).
2. Select **Country** first. This sets the fictional seller and buyer, currency, formats and VAT rates. There are no seller or buyer input fields.
3. Choose **Format** and set **Type** to **Invoice** or **Credit note**. Check **Process (BT-23)** after changing the format or type. When only one process applies, the field shows it and is disabled.
4. Check **Invoice number** and **Issue date**. For a credit note, fill in **Preceding invoice** and **Its date** too.

Numbers accept 1 to 35 letters (A–Z, a–z), digits or the characters `-`, `+`, `_` and `/`. Use `YYYY-MM-DD` for dates from 2000 through 2099. FatturaPA takes at most 20 characters, one of them a digit. KSeF takes dates from 2017 through 2048.

## Choose a country and format

Every country offers **Peppol BIS Billing 3.0 (UBL XML)** and **Peppol BIS Self-Billing 3.0 (UBL XML)**. The table shows the other choices and the rates offered by the form.

| Country | Currency | VAT rates (%) | Additional formats |
| --- | --- | --- | --- |
| Austria | EUR | 20, 13, 10, 4.9, 0 | **ebInterface 6.1 (XML)** |
| Belgium | EUR | 21, 12, 6, 0 | None |
| France | EUR | 20, 10, 5.5, 0 | **Factur-X EN 16931 (PDF)**, **Factur-X EXTENDED (PDF)**, **France CTC EXTENDED-CTC-FR (CII XML)** |
| Germany | EUR | 19, 7, 0 | **XRechnung 3.0 (UBL XML)**, **XRechnung 3.0 (CII XML)**, **ZUGFeRD EN 16931 (PDF)**, **ZUGFeRD XRECHNUNG (PDF)** |
| Italy | EUR | 22, 10, 5, 4, 0 | **FatturaPA 1.2 (XML)** |
| Poland | PLN | 23, 8, 5, 0 | **KSeF FA(3) (XML)** |
| Spain | EUR | 21, 10, 4, 0 | None |
| United Kingdom | GBP | 20, 5, 0 | None |

Changing country resets the format and adjusts the rates on existing lines. Recheck both before creating the file. The Austrian Peppol sample uses scheme `9914` VAT endpoints and omits the optional legal registration identifier. Austria's reduced rate of 4.9% for basic foodstuffs applies from 1 July 2026.

### ebInterface

For Austria, **ebInterface 6.1 (XML)** creates an invoice as e-Rechnung.gv.at expects it, with a supplier number, an order reference, a delivery date and a bank transfer. All of these are invented, so do not submit the file. ebInterface has no process and no electronic addresses. **Process (BT-23)** is therefore disabled.

### FatturaPA and KSeF

For Italy, **FatturaPA 1.2 (XML)** creates an invoice between companies (type `TD01`) or its credit note (`TD04`). For Poland, **KSeF FA(3) (XML)** creates an invoice (`VAT`). Poland has no credit note. **Credit note** therefore creates a correcting invoice (`KOR`) that takes back the whole amount, so its quantities and amounts are negative.

A discount or charge on the whole invoice becomes a line of its own in both formats. The companies, the bank account and the reasons for a VAT rate of zero are invented, so do not submit the file. **Process (BT-23)** is disabled. A FatturaPA description can hold the letters of Western Europe only, without the € sign.

### Self-billing

In self-billing the buyer issues the invoice for the seller. Choose **Peppol BIS Self-Billing 3.0 (UBL XML)** to create one. **Seller** and **Buyer** keep their roles, so the seller is still the party that supplied the goods or services. The invoice has type code `389` and the credit note `261`.

## Choose a process

| Format | Available processes |
| --- | --- |
| Peppol BIS Billing | **Billing** or **Billing with response** |
| Peppol BIS Self-Billing | **Self-billing** or **Billing with response** |
| Either Peppol format in France | Also **France, regulated** and **France, non-regulated** |
| French Factur-X and EXTENDED-CTC-FR | **Services** (`S1`), **Goods** (`B1`) or **Goods and services** (`M1`). Invoices also offer the already paid variants `S2`, `B2` and `M2`. |
| German XRechnung and ZUGFeRD | **Billing** |
| Austrian ebInterface, Italian FatturaPA and Polish KSeF | None |

For an already paid invoice, **Paid** equals the total and **Amount due** is zero. Credit notes omit the already paid choices.

## Edit lines and adjustments

1. Start with the two sample lines. Edit a description, quantity, net price and VAT rate. Use **Add line** or remove a row to keep between one and five lines.
2. Choose **Add discount** or **Add charge**. You can have up to five adjustments in total. A charge appears as **Freight charge**.
3. Enter a positive amount before VAT. Apply it to one line to use that line's rate, or to the whole invoice and choose its VAT rate.
4. Watch **Totals** update. A discount cannot make a line or the taxable amount at a rate negative.

Use a decimal point and omit thousands separators. For example, enter `1250.50`.

| Field | Limit |
| --- | --- |
| Description | 1 to 100 characters |
| Quantity | Above zero through 9,999, up to three decimal places |
| Net price | Above zero through 99,999.99, up to four decimal places |
| Discount or charge | Above zero through 99,999.99, up to two decimal places |

### Try a discount on the French sample

1. Start with the initial French invoice. The two lines are two consulting days at 450.00 each and five training manuals at 24.90 each.
2. Check the VAT rates of 20% and 5.5%. The net is 1,024.50 EUR. VAT is rounded per rate, giving 180.00 EUR and 6.85 EUR. The total is 1,211.35 EUR.
3. Choose **Add discount**, apply it to line 1 and enter `10.00`. The taxable amount at 20% falls by 10.00 EUR. VAT falls by 2.00 EUR and the new total is 1,199.35 EUR.

## Save and open the sample

1. Correct any errors shown on the form. Use **Go to field** when offered.
2. Choose **Create and open** and select a destination. XML formats use `.xml` and hybrid formats use `.pdf`.
3. Inspect the generated file and its [validation results](validate.md). French Factur-X and EXTENDED-CTC-FR samples use **France CTC**. Other formats use **Auto**.

To practise correcting a finding, edit the sample on the **XML** tab and validate it again.

[Back to the guide](README.md)

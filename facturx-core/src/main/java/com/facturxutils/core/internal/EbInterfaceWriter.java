package com.facturxutils.core.internal;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Totals;
import com.facturxutils.core.TestInvoice.VatTotal;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Writes a {@link TestInvoice} as ebInterface 6.1, with what e-Rechnung.gv.at asks for beyond the schema. Elements
 * are appended in the order of the schema.
 */
public final class EbInterfaceWriter {
    private static final int PAYMENT_DAYS = 30;
    /** The form of a federal order reference: the purchasing group, a colon and the buyer's own reference. */
    private static final String ORDER_REFERENCE = "Z01:TEST-REFERENCE";
    /** The example numbers of the portal's documentation and of the IBAN registry. They belong to nobody. */
    private static final String SUPPLIER_NUMBER = "50012345";
    private static final String EXAMPLE_IBAN = "AT611904300234573201";

    private final TestInvoice invoice;
    private final String namespace;
    private final Document document = XmlSupport.newDocument();

    private EbInterfaceWriter(TestInvoice invoice) {
        this.invoice = invoice;
        this.namespace = invoice.format().specification();
    }

    public static byte[] write(TestInvoice invoice) {
        return new EbInterfaceWriter(invoice).write().getBytes(StandardCharsets.UTF_8);
    }

    private String write() {
        Element root = document.createElementNS(namespace, "Invoice");
        root.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns", namespace);
        root.setAttribute("GeneratingSystem", "Fakt-utils");
        root.setAttribute("DocumentType", invoice.format().typeCode(invoice.creditNote()));
        root.setAttribute("InvoiceCurrency", invoice.country().currency());
        root.setAttribute("Language", "en");
        document.appendChild(root);

        text(root, "InvoiceNumber", invoice.number());
        text(root, "InvoiceDate", invoice.issueDate().toString());
        if (invoice.creditNote()) {
            Element related = group(root, "RelatedDocument");
            text(related, "InvoiceNumber", invoice.precedingNumber());
            text(related, "InvoiceDate", invoice.precedingDate().toString());
            text(related, "DocumentType", invoice.format().typeCode(false));
        }
        text(group(root, "Delivery"), "Date", invoice.issueDate().toString());
        Element biller = group(root, "Biller");
        text(biller, "VATIdentificationNumber", invoice.country().seller().vatId());
        address(biller, invoice.country().seller(), true);
        text(biller, "InvoiceRecipientsBillerID", SUPPLIER_NUMBER);
        Element recipient = group(root, "InvoiceRecipient");
        text(recipient, "VATIdentificationNumber", invoice.country().buyer().vatId());
        text(group(recipient, "OrderReference"), "OrderID", ORDER_REFERENCE);
        address(recipient, invoice.country().buyer(), false);

        Totals totals = invoice.totals();
        Element lines = group(group(root, "Details"), "ItemList");
        for (int index = 0; index < invoice.lines().size(); index++) {
            line(lines, index, totals.lineAmounts().get(index));
        }
        invoiceAdjustments(root, totals);
        Element tax = group(root, "Tax");
        for (VatTotal vat : totals.vat()) {
            amount(taxItem(tax, vat.taxable(), vat.rate()), "TaxAmount", vat.tax());
        }
        amount(root, "TotalGrossAmount", totals.total());
        amount(root, "PayableAmount", totals.due());
        Element payment = group(root, "PaymentMethod");
        if (invoice.creditNote() || totals.due().signum() == 0) {
            group(payment, "NoPayment");
        } else {
            Element account = group(group(payment, "UniversalBankTransaction"), "BeneficiaryAccount");
            text(account, "IBAN", EXAMPLE_IBAN);
            text(account, "BankAccountOwner", invoice.country().seller().name());
            text(group(root, "PaymentConditions"), "DueDate", invoice.issueDate().plusDays(PAYMENT_DAYS).toString());
        }
        return XmlSupport.serializeIndented(document);
    }

    private void address(Element parent, Company company, boolean email) {
        Element address = group(parent, "Address");
        text(address, "Name", company.name());
        text(address, "Street", company.street());
        text(address, "Town", company.city());
        text(address, "ZIP", company.postalCode());
        text(address, "Country", invoice.country().label()).setAttribute("CountryCode", invoice.country().code());
        if (email) {
            text(address, "Email", "test@example.com");
        }
    }

    private void line(Element parent, int index, BigDecimal lineAmount) {
        Line line = invoice.lines().get(index);
        Element element = group(parent, "ListLineItem");
        text(element, "PositionNumber", Integer.toString(index + 1));
        text(element, "Description", line.description());
        text(element, "Quantity", line.quantity().toPlainString()).setAttribute("Unit", "C62");
        amount(element, "UnitPrice", line.netPrice());
        List<Adjustment> own = invoice.adjustments().stream().filter(change -> change.line() == index).toList();
        if (!own.isEmpty()) {
            Element changes = group(element, "ReductionAndSurchargeListLineItemDetails");
            for (Adjustment change : own) {
                adjustment(changes, change, change.charge() ? "SurchargeListLineItem" : "ReductionListLineItem",
                    line.amount());
            }
        }
        taxItem(element, lineAmount, line.vatRate());
        amount(element, "LineItemAmount", lineAmount);
    }

    private void invoiceAdjustments(Element root, Totals totals) {
        List<Adjustment> own = invoice.adjustments().stream()
            .filter(change -> change.line() == Adjustment.WHOLE_INVOICE).toList();
        if (own.isEmpty()) {
            return;
        }
        Element changes = group(root, "ReductionAndSurchargeDetails");
        for (Adjustment change : own) {
            Element element = adjustment(changes, change, change.charge() ? "Surcharge" : "Reduction", totals.lines());
            taxItem(element, change.amount(), change.vatRate());
        }
    }

    private Element adjustment(Element parent, Adjustment change, String name, BigDecimal base) {
        Element element = group(parent, name);
        amount(element, "BaseAmount", base);
        amount(element, "Amount", change.amount());
        text(element, "Comment", change.charge() ? "Freight service" : "Discount");
        return element;
    }

    private Element taxItem(Element parent, BigDecimal taxable, BigDecimal rate) {
        Element item = group(parent, "TaxItem");
        amount(item, "TaxableAmount", taxable);
        text(item, "TaxPercent", rate.toPlainString()).setAttribute("TaxCategoryCode", rate.signum() == 0 ? "Z" : "S");
        return item;
    }

    private Element group(Element parent, String name) {
        Element element = document.createElementNS(namespace, name);
        parent.appendChild(element);
        return element;
    }

    private Element text(Element parent, String name, String value) {
        Element element = group(parent, name);
        element.setTextContent(value);
        return element;
    }

    private void amount(Element parent, String name, BigDecimal value) {
        text(parent, name, value.toPlainString());
    }
}

package com.facturxutils.core.internal;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Totals;
import com.facturxutils.core.TestInvoice.VatTotal;
import com.facturxutils.core.ValidationProfile;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/**
 * Writes a {@link TestInvoice} as a UBL 2.1 invoice or credit note. The CII and PDF formats are made from this
 * UBL by the application's own conversion, so it also holds what their rules ask for. Elements are appended in
 * the order of the UBL schema.
 */
public final class TestInvoiceWriter {
    private static final String UBL = "urn:oasis:names:specification:ubl:schema:xsd:";
    private static final String CAC = UBL + "CommonAggregateComponents-2";
    private static final String CBC = UBL + "CommonBasicComponents-2";
    private static final int PAYMENT_DAYS = 30;

    private final TestInvoice invoice;
    private final String currency;
    private final Document document = XmlSupport.newDocument();

    private TestInvoiceWriter(TestInvoice invoice) {
        this.invoice = invoice;
        this.currency = invoice.country().currency();
    }

    public static byte[] write(TestInvoice invoice) {
        return new TestInvoiceWriter(invoice).write().getBytes(StandardCharsets.UTF_8);
    }

    private String write() {
        boolean creditNote = invoice.creditNote();
        Country country = invoice.country();
        Format format = invoice.format();
        String name = creditNote ? "CreditNote" : "Invoice";
        Element root = document.createElementNS(UBL + name + "-2", name);
        root.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns", UBL + name + "-2");
        root.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:cac", CAC);
        root.setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:cbc", CBC);
        document.appendChild(root);

        text(root, "CustomizationID", format.specification());
        text(root, "ProfileID", invoice.process().value());
        text(root, "ID", invoice.number());
        text(root, "IssueDate", invoice.issueDate().toString());
        if (!creditNote) {
            // An invoice that is already paid was due when it was issued.
            text(root, "DueDate", invoice.issueDate()
                .plusDays(invoice.process().alreadyPaid() ? 0 : PAYMENT_DAYS).toString());
        }
        text(root, name + "TypeCode", format.typeCode(creditNote));
        if (format.validationProfile() == ValidationProfile.FRANCE_CTC) {
            // The three notes the French rules want on every invoice (BR-FR-05).
            text(root, "Note", "#PMT#Indemnité forfaitaire pour frais de recouvrement : 40 EUR");
            text(root, "Note", "#PMD#Pénalités de retard : trois fois le taux d'intérêt légal");
            text(root, "Note", "#AAB#Pas d'escompte pour paiement anticipé");
        }
        text(root, "DocumentCurrencyCode", currency);
        text(root, "BuyerReference", "TEST-REFERENCE");
        if (creditNote) {
            Element reference = group(group(root, "BillingReference"), "InvoiceDocumentReference");
            text(reference, "ID", invoice.precedingNumber());
            text(reference, "IssueDate", invoice.precedingDate().toString());
        }
        party(group(root, "AccountingSupplierParty"), country.seller(), true);
        party(group(root, "AccountingCustomerParty"), country.buyer(), false);
        text(group(root, "Delivery"), "ActualDeliveryDate", invoice.issueDate().toString());
        if (country == Country.GERMANY) {
            // The German rules want payment instructions. Code 1 (not defined) needs no bank account, so the page
            // drawn from the XML gets no payment QR code that someone could scan.
            text(group(root, "PaymentMeans"), "PaymentMeansCode", "1");
        }
        if (creditNote) {
            text(group(root, "PaymentTerms"), "Note", PAYMENT_DAYS + " days");
        }
        for (Adjustment adjustment : invoice.adjustments()) {
            if (adjustment.line() == Adjustment.WHOLE_INVOICE) {
                taxCategory(adjustment(root, adjustment), "TaxCategory", adjustment.vatRate());
            }
        }
        totals(root, invoice.totals());
        for (int index = 0; index < invoice.lines().size(); index++) {
            line(root, index);
        }
        return XmlSupport.serializeIndented(document);
    }

    private void party(Element parent, Company company, boolean seller) {
        Element party = group(parent, "Party");
        text(party, "EndpointID", company.endpointId()).setAttribute("schemeID", company.endpointScheme());
        Element address = group(party, "PostalAddress");
        text(address, "StreetName", company.street());
        text(address, "CityName", company.city());
        text(address, "PostalZone", company.postalCode());
        if (!company.region().isEmpty()) {
            text(address, "CountrySubentity", company.region());
        }
        text(group(address, "Country"), "IdentificationCode", invoice.country().code());
        Element tax = group(party, "PartyTaxScheme");
        text(tax, "CompanyID", company.vatId());
        text(group(tax, "TaxScheme"), "ID", "VAT");
        Element legal = group(party, "PartyLegalEntity");
        text(legal, "RegistrationName", company.name());
        if (!company.legalId().isEmpty()) {
            Element legalId = text(legal, "CompanyID", company.legalId());
            if (!company.legalIdScheme().isEmpty()) {
                legalId.setAttribute("schemeID", company.legalIdScheme());
            }
        }
        if (seller && invoice.country() == Country.GERMANY) {
            // The German rules want a contact. The number is one the German regulator keeps free for fiction.
            Element contact = group(party, "Contact");
            text(contact, "Name", "Erika Mustermann");
            text(contact, "Telephone", "+49 30 23125000");
            text(contact, "ElectronicMail", "test@example.com");
        }
    }

    private void totals(Element root, Totals totals) {
        Element tax = group(root, "TaxTotal");
        amount(tax, "TaxAmount", totals.tax());
        for (VatTotal vat : totals.vat()) {
            Element subtotal = group(tax, "TaxSubtotal");
            amount(subtotal, "TaxableAmount", vat.taxable());
            amount(subtotal, "TaxAmount", vat.tax());
            taxCategory(subtotal, "TaxCategory", vat.rate());
        }
        Element monetary = group(root, "LegalMonetaryTotal");
        amount(monetary, "LineExtensionAmount", totals.lines());
        amount(monetary, "TaxExclusiveAmount", totals.net());
        amount(monetary, "TaxInclusiveAmount", totals.total());
        if (totals.discounts().signum() > 0) {
            amount(monetary, "AllowanceTotalAmount", totals.discounts());
        }
        if (totals.charges().signum() > 0) {
            amount(monetary, "ChargeTotalAmount", totals.charges());
        }
        if (invoice.process().alreadyPaid()) {
            amount(monetary, "PrepaidAmount", totals.paid());
        }
        amount(monetary, "PayableAmount", totals.due());
    }

    private void line(Element root, int index) {
        Line line = invoice.lines().get(index);
        Element element = group(root, invoice.creditNote() ? "CreditNoteLine" : "InvoiceLine");
        text(element, "ID", Integer.toString(index + 1));
        text(element, invoice.creditNote() ? "CreditedQuantity" : "InvoicedQuantity", line.quantity().toPlainString())
            .setAttribute("unitCode", "C62");
        amount(element, "LineExtensionAmount", invoice.totals().lineAmounts().get(index));
        for (Adjustment adjustment : invoice.adjustments()) {
            if (adjustment.line() == index) {
                adjustment(element, adjustment);
            }
        }
        Element item = group(element, "Item");
        text(item, "Name", line.description());
        taxCategory(item, "ClassifiedTaxCategory", line.vatRate());
        amount(group(element, "Price"), "PriceAmount", line.netPrice());
    }

    private Element adjustment(Element parent, Adjustment adjustment) {
        Element element = group(parent, "AllowanceCharge");
        text(element, "ChargeIndicator", Boolean.toString(adjustment.charge()));
        text(element, "AllowanceChargeReasonCode", adjustment.charge() ? "FC" : "95");
        text(element, "AllowanceChargeReason", adjustment.charge() ? "Freight service" : "Discount");
        amount(element, "Amount", adjustment.amount().setScale(2));
        return element;
    }

    private void taxCategory(Element parent, String name, BigDecimal rate) {
        Element category = group(parent, name);
        text(category, "ID", rate.signum() == 0 ? "Z" : "S");
        text(category, "Percent", rate.toPlainString());
        text(group(category, "TaxScheme"), "ID", "VAT");
    }

    private Element group(Element parent, String name) {
        return append(parent, CAC, "cac:" + name);
    }

    private Element text(Element parent, String name, String value) {
        Element element = append(parent, CBC, "cbc:" + name);
        element.setTextContent(value);
        return element;
    }

    private void amount(Element parent, String name, BigDecimal value) {
        text(parent, name, value.toPlainString()).setAttribute("currencyID", currency);
    }

    private Element append(Element parent, String namespace, String name) {
        Element element = document.createElementNS(namespace, name);
        parent.appendChild(element);
        return element;
    }
}

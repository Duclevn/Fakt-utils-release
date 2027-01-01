package com.facturxutils.core;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;

/**
 * ebInterface, the Austrian XML invoice format, which is neither CII nor UBL: what the app reads from it, and the
 * content rules that e-Rechnung.gv.at, the Austrian public sector's portal, adds to the schema.
 *
 * <p>The rules follow https://www.erechnung.gv.at/erb/en_GB/tec_formats_ebinterface (read on 2027-01-01). The
 * portal's own schemas are not free to redistribute, so they are written here. They are warnings: an invoice
 * between companies need not follow them.
 */
final class EbInterfaceSupport extends NationalFormat {
    static final String SYNTAX = "ebinterface";
    static final String VES_PREFIX = "at.ebinterface:invoice:";
    /** The versions that e-Rechnung.gv.at takes; it refuses 4.0 to 4.2 since April 2022 and 3.x since 2016. */
    static final List<String> VERSIONS = List.of("4.3", "5.0", "6.0", "6.1");

    private static final Pattern NAMESPACE = Pattern.compile("http://www\\.ebinterface\\.at/schema/(\\d+)p(\\d+)/");
    private static final Pattern FEDERAL_ORDER_NUMBER = Pattern.compile("[0-9]{10}");
    private static final Set<String> DOCUMENT_TYPES = Set.of(
        "Invoice", "InvoiceForAdvancePayment", "InvoiceForPartialDelivery", "FinalSettlement", "CreditMemo");
    private static final int MAX_LINES = 999;
    private static final int MAX_DISCOUNTS = 2;
    private static final int MAX_DELIVERY_DESCRIPTION = 500;
    private static final int MAX_DECIMALS = 4;

    @Override
    boolean matches(Element root) {
        return !version(root).isEmpty();
    }

    /** The ebInterface version of the document, such as {@code 6.1}, or empty for any other XML. */
    private static String version(Element root) {
        Matcher matcher = NAMESPACE.matcher(Objects.toString(root.getNamespaceURI(), ""));
        return "Invoice".equals(root.getLocalName()) && matcher.matches()
            ? matcher.group(1) + "." + matcher.group(2) : "";
    }

    @Override
    String syntax() {
        return SYNTAX;
    }

    @Override
    ValidationLayer layer() {
        return ValidationLayer.AT_GOV;
    }

    @Override
    String profileName(Element root) {
        return "ebInterface " + version(root);
    }

    @Override
    String vesId(Element root) {
        return VERSIONS.contains(version(root)) ? VES_PREFIX + version(root) : "";
    }

    @Override
    Finding unsupported(String profileName) {
        return new Finding("EBINTERFACE-VERSION", profileName + " is not supported. e-Rechnung.gv.at accepts the versions "
            + String.join(", ", VERSIONS) + ".");
    }

    @Override
    Finding scope(String profileName) {
        return new Finding("EBINTERFACE-SCOPE", "Checked: the " + profileName
            + " schema and the content rules of e-Rechnung.gv.at. The amounts were not recalculated.");
    }

    @Override
    InvoiceSummary summarize(Element root, FacturxService.DocumentIdentity identity) {
        return new InvoiceSummary(
            text(root, "InvoiceNumber"),
            attribute(root, "DocumentType"),
            text(root, "InvoiceDate"),
            text(root, "Biller", "Address", "Name"),
            text(root, "InvoiceRecipient", "Address", "Name"),
            attribute(root, "InvoiceCurrency"),
            lines(root).size(),
            taxTotal(root),
            text(root, "TotalGrossAmount"),
            text(root, "PayableAmount"),
            Objects.toString(root.getNamespaceURI(), ""),
            identity.syntaxId(),
            identity.profileName(),
            identity.vesId());
    }

    @Override
    List<NationalPage> pages(Element root, Locale language) {
        return new EbInterfacePages(root, new NationalPageTexts(language, "at")).read(profileName(root));
    }

    @Override
    InvoicePartyDetails partyDetails(Element root, PeppolParty party) {
        Element element = child(root, party == PeppolParty.SELLER ? "Biller" : "InvoiceRecipient");
        return new InvoicePartyDetails(party, text(element, "VATIdentificationNumber"), "",
            attribute(child(element, "Address", "Country"), "CountryCode"));
    }

    /** ebInterface states the tax per rate only: {@code Tax/TaxItem}, and {@code Tax/VAT/VATItem} in version 4. */
    private static String taxTotal(Element root) {
        Element tax = child(root, "Tax");
        List<Element> items = new ArrayList<>(children(tax, "TaxItem"));
        items.addAll(children(child(tax, "VAT"), "VATItem"));
        return plain(sum(items.stream()
            .map(item -> text(item, "TaxAmount").isEmpty() ? text(item, "Amount") : text(item, "TaxAmount")).toList()));
    }

    @Override
    void addRules(ValidationReport report, Element root, byte[] xml) {
        PublicSectorRules rules = new PublicSectorRules(report, root);
        rules.header();
        rules.orders();
        rules.lineValues();
        rules.payment();
    }

    private static List<Element> lines(Element root) {
        return children(child(root, "Details"), "ItemList").stream()
            .flatMap(list -> children(list, "ListLineItem").stream()).toList();
    }

    /** A warning for each rule of e-Rechnung.gv.at that the invoice breaks. */
    private static final class PublicSectorRules extends Rules {
        PublicSectorRules(ValidationReport report, Element root) {
            super(report, ValidationLayer.AT_GOV, root);
        }

        private void header() {
            if (!DOCUMENT_TYPES.contains(attribute(root, "DocumentType"))) {
                warn("AT-GOV-DOCUMENT-TYPE", root, "The document type " + attribute(root, "DocumentType")
                    + " is not accepted. Use Invoice, InvoiceForAdvancePayment, InvoiceForPartialDelivery, FinalSettlement"
                    + " or CreditMemo.");
            }
            Element biller = child(root, "Biller");
            if (text(biller, "InvoiceRecipientsBillerID").isEmpty()) {
                warn("AT-GOV-SUPPLIER-NUMBER", biller, "The supplier number (InvoiceRecipientsBillerID) is missing.");
            }
            if (text(biller, "Address", "Email").isEmpty() && text(biller, "Contact", "Email").isEmpty()) {
                warn("AT-GOV-EMAIL", biller, "An email address of the biller is missing.");
            }
            List<Element> deliveries = new ArrayList<>(children(root, "Delivery"));
            boolean everyLine = true;
            for (Element line : lines(root)) {
                List<Element> own = children(line, "Delivery");
                everyLine &= !own.isEmpty();
                deliveries.addAll(own);
            }
            if (child(root, "Delivery") == null && !everyLine) {
                warn("AT-GOV-DELIVERY", root, "The delivery date or service period is missing.");
            }
            for (Element delivery : deliveries) {
                if (text(delivery, "Description").length() > MAX_DELIVERY_DESCRIPTION) {
                    warn("AT-GOV-DELIVERY-TEXT", child(delivery, "Description"),
                        "The delivery description is longer than 500 characters.");
                }
            }
        }

        private void orders() {
            Element recipient = child(root, "InvoiceRecipient");
            String order = text(recipient, "OrderReference", "OrderID");
            if (order.isEmpty()) {
                warn("AT-GOV-ORDER", recipient, "The order reference (OrderReference/OrderID) is missing.");
                return;
            }
            boolean federalOrderNumber = FEDERAL_ORDER_NUMBER.matcher(order).matches();
            for (Element line : lines(root)) {
                Element reference = child(line, "InvoiceRecipientsOrderReference");
                if (reference == null) {
                    if (federalOrderNumber) {
                        warn("AT-GOV-ORDER-POSITION", line, "A 10-digit federal order number needs the number of the order"
                            + " position in every line (InvoiceRecipientsOrderReference/OrderPositionNumber).");
                    }
                    continue;
                }
                if (!text(reference, "OrderID").equals(order)) {
                    warn("AT-GOV-ONE-ORDER", reference, "The line names another order than the invoice. An invoice may"
                        + " refer to one order only.");
                }
                if (federalOrderNumber && !text(reference, "OrderPositionNumber").matches("[0-9]+")) {
                    warn("AT-GOV-ORDER-POSITION", reference, "A 10-digit federal order number needs the number of the order"
                        + " position in every line (InvoiceRecipientsOrderReference/OrderPositionNumber).");
                }
            }
        }

        private void lineValues() {
            List<Element> lines = lines(root);
            Element details = child(root, "Details");
            if (lines.size() > MAX_LINES || children(details, "BelowTheLineItem").size() > MAX_LINES) {
                warn("AT-GOV-LINES", details, "The invoice has more than 999 lines.");
            }
            for (Element line : lines) {
                Element price = child(line, "UnitPrice");
                String base = attribute(price, "BaseQuantity");
                if (!base.isEmpty() && !divides(text(line, "Quantity"), base) && !divides(text(line, "UnitPrice"), base)) {
                    warn("AT-GOV-BASE-QUANTITY", price, "Neither the quantity nor the unit price divided by BaseQuantity"
                        + " has at most 4 decimals.");
                }
            }
        }

        /** Whether the quotient of two numbers of the document has at most four decimals. */
        private static boolean divides(String value, String base) {
            BigDecimal dividend = decimal(value);
            BigDecimal divisor = decimal(base);
            return dividend != null && divisor != null && divisor.signum() != 0
                && dividend.movePointRight(MAX_DECIMALS).remainder(divisor).signum() == 0;
        }

        private void payment() {
            for (Element discount : discounts()) {
                BigDecimal percentage = decimal(text(discount, "Percentage"));
                if (percentage != null && (percentage.signum() <= 0 || percentage.compareTo(new BigDecimal(100)) >= 0)) {
                    warn("AT-GOV-DISCOUNT", discount, "A cash discount must be above 0 % and below 100 %.");
                }
            }
            if (discounts().size() > MAX_DISCOUNTS) {
                warn("AT-GOV-DISCOUNTS", child(root, "PaymentConditions"), "The invoice has more than 2 cash discounts.");
            }

            BigDecimal payable = decimal(text(root, "PayableAmount"));
            int sign = payable == null ? 0 : payable.signum();
            // A credit note with a negative amount is an invoice, and the other way round.
            boolean creditNote = "CreditMemo".equals(attribute(root, "DocumentType")) ? sign >= 0 : sign < 0;
            Element method = child(root, "PaymentMethod");
            if (method == null) {
                if (!creditNote) {
                    warn("AT-GOV-PAYMENT", root, "The payment method is missing.");
                }
                return;
            }
            if (child(method, "NoPayment") != null && !creditNote && sign != 0) {
                warn("AT-GOV-NO-PAYMENT", method, "NoPayment is for credit notes and invoices with nothing to pay.");
            }
            if (child(method, "PaymentCard") != null || child(method, "OtherPayment") != null) {
                warn("AT-GOV-PAYMENT-METHOD", method, "PaymentCard and OtherPayment are not accepted. Use"
                    + " UniversalBankTransaction or SEPADirectDebit.");
            }
            Element transfer = child(method, "UniversalBankTransaction");
            if (transfer != null) {
                List<Element> accounts = children(transfer, "BeneficiaryAccount");
                if (accounts.size() != 1) {
                    warn("AT-GOV-ACCOUNT", transfer, "A bank transfer needs exactly one BeneficiaryAccount.");
                }
                for (Element account : accounts) {
                    if (text(account, "IBAN").isEmpty()) {
                        warn("AT-GOV-IBAN", account, "The IBAN of the account is missing.");
                    }
                }
            }
            Element debit = child(method, "SEPADirectDebit");
            if (debit != null) {
                List<String> missing = List.of("Type", "IBAN", "BankAccountOwner", "CreditorID", "MandateReference",
                    "DebitCollectionDate").stream().filter(name -> text(debit, name).isEmpty()).toList();
                if (!missing.isEmpty()) {
                    warn("AT-GOV-DIRECT-DEBIT", debit, "The SEPA direct debit lacks " + String.join(", ", missing) + ".");
                }
            }
        }

        private List<Element> discounts() {
            return children(child(root, "PaymentConditions"), "Discount");
        }
    }
}

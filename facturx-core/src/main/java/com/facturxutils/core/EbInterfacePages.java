package com.facturxutils.core;

import com.helger.phlox.api.model.PhloxBuyer;
import com.helger.phlox.api.model.PhloxContact;
import com.helger.phlox.api.model.PhloxCreditTransfer;
import com.helger.phlox.api.model.PhloxDeliveryInformation;
import com.helger.phlox.api.model.PhloxDirectDebit;
import com.helger.phlox.api.model.PhloxDocumentAllowance;
import com.helger.phlox.api.model.PhloxDocumentCharge;
import com.helger.phlox.api.model.PhloxDocumentTotals;
import com.helger.phlox.api.model.PhloxEarlyPaymentDiscount;
import com.helger.phlox.api.model.PhloxInvoice;
import com.helger.phlox.api.model.PhloxInvoiceLine;
import com.helger.phlox.api.model.PhloxInvoicingPeriod;
import com.helger.phlox.api.model.PhloxItem;
import com.helger.phlox.api.model.PhloxItemClassification;
import com.helger.phlox.api.model.PhloxLineAllowance;
import com.helger.phlox.api.model.PhloxLineCharge;
import com.helger.phlox.api.model.PhloxLineVat;
import com.helger.phlox.api.model.PhloxPaymentCard;
import com.helger.phlox.api.model.PhloxPaymentInstructions;
import com.helger.phlox.api.model.PhloxPaymentTerms;
import com.helger.phlox.api.model.PhloxPostalAddress;
import com.helger.phlox.api.model.PhloxPriceDetails;
import com.helger.phlox.api.model.PhloxProcessControl;
import com.helger.phlox.api.model.PhloxSeller;
import com.helger.phlox.api.model.PhloxThirdPartyCharge;
import com.helger.phlox.api.model.PhloxVatBreakdown;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.w3c.dom.Element;

/** The pages of an ebInterface invoice, versions 4.3 to 6.1. */
final class EbInterfacePages extends NationalPageReader {
    private static final BigDecimal HUNDRED = new BigDecimal(100);

    private final Element root;
    private final PhloxInvoice invoice = new PhloxInvoice();
    private final Map<String, String> labels = new HashMap<>();

    EbInterfacePages(Element root, NationalPageTexts texts) {
        super(texts);
        this.root = root;
    }

    @Override
    Set<String> flags() {
        return Set.of("IsDuplicate", "ManualProcessing", "ConsolidatorPayable", "DiscountFlag", "SuppressZero", "NoPayment");
    }

    @Override
    Set<String> groups() {
        return Set.of();
    }

    List<NationalPage> read(String profileName) {
        invoice.setNumber(text(root, "InvoiceNumber"))
            .setIssueDate(date(root, "InvoiceDate"))
            .setTypeCode(documentType(attribute(root, "DocumentType")))
            .setCurrency(attribute(root, "InvoiceCurrency"))
            .setProcessControl(new PhloxProcessControl().setSpecificationIdentifier(profileName));
        earlierDocuments();
        seller(child(root, "Biller"));
        buyer(child(root, "InvoiceRecipient"));
        delivery(child(root, "Delivery"));
        lines();
        adjustments(child(root, "ReductionAndSurchargeDetails"));
        taxes(child(root, "Tax"));
        totals();
        payment();
        note(invoice, "", text(root, "Comment"));
        for (String description : List.of("HeaderDescription", "FooterDescription")) {
            note(invoice, "", text(child(root, "Details"), description));
        }
        notes(invoice, root);
        return List.of(new NationalPage(invoice, labels));
    }

    private String documentType(String type) {
        String name = texts.meaning("DocumentType", type);
        return name.isEmpty() ? type : name;
    }

    private void earlierDocuments() {
        List<Element> documents = new ArrayList<>(children(root, "CancelledOriginalDocument"));
        documents.addAll(children(root, "RelatedDocument"));
        for (Element document : documents) {
            String number = text(document, "InvoiceNumber");
            String day = texts.date(date(document, "InvoiceDate"));
            String type = documentType(text(document, "DocumentType"));
            term(invoice.additionalTerms(), texts.field(document.getLocalName()), dotted(number, day, type, joined(rest(document))));
        }
    }

    // ---- Parties ----

    private void seller(Element party) {
        PhloxSeller seller = new PhloxSeller().setVatIdentifier(text(party, "VATIdentificationNumber"));
        Element address = child(party, "Address");
        seller.setName(text(address, "Name"));
        seller.setTradingName(orNull(text(address, "TradingName")));
        seller.setPostalAddress(address(address));
        seller.setContact(contact(party));
        invoice.setSeller(seller);
        reference("app.sales.order", child(party, "OrderReference"));
        terms(seller.additionalTerms(), partyRest(party));
    }

    private void buyer(Element party) {
        PhloxBuyer buyer = new PhloxBuyer().setVatIdentifier(text(party, "VATIdentificationNumber"));
        Element address = child(party, "Address");
        buyer.setName(text(address, "Name"));
        buyer.setTradingName(orNull(text(address, "TradingName")));
        buyer.setPostalAddress(address(address));
        buyer.setContact(contact(party));
        invoice.setBuyer(buyer);
        reference("app.purchase.order", child(party, "OrderReference"));
        terms(buyer.additionalTerms(), partyRest(party));
    }

    /** What is left of the address and contact goes by its own names, like the rest of the party. */
    private List<Entry> partyRest(Element party) {
        List<Entry> entries = new ArrayList<>();
        for (Element number : children(party, "FurtherIdentification")) {
            String kind = attribute(number, "IdentificationType");
            entries.add(new Entry(kind.isEmpty() ? texts.field("FurtherIdentification") : kind, own(number)));
        }
        entries.addAll(rest(child(party, "Address")));
        entries.addAll(rest(child(party, "Contact")));
        entries.addAll(rest(party));
        return entries;
    }

    private PhloxPostalAddress address(Element address) {
        if (address == null) {
            return null;
        }
        String poBox = text(address, "POBox");
        Element country = child(address, "Country");
        String code = attribute(country, "CountryCode");
        String name = own(country);
        return new PhloxPostalAddress()
            .setLine1(orNull(text(address, "Street")))
            .setLine2(poBox.isEmpty() ? null : texts.field("POBox") + " " + poBox)
            .setCity(text(address, "Town"))
            .setPostCode(text(address, "ZIP"))
            .setCountryCode(code.isEmpty() ? name : code);
    }

    /** Version 4 keeps the contact in the address, as a name only. */
    private PhloxContact contact(Element party) {
        Element address = child(party, "Address");
        Element contact = child(party, "Contact");
        Element source = contact == null ? address : contact;
        String name = contact == null ? text(address, "Contact") : joined(" ", text(contact, "Salutation"), text(contact, "Name"));
        PhloxContact result = new PhloxContact()
            .setName(orNull(name))
            .setTelephone(orNull(text(source, "Phone")))
            .setEmail(orNull(text(source, "Email")));
        return result.isEmpty() ? null : result;
    }

    private void reference(String label, Element reference) {
        if (reference == null) {
            return;
        }
        String number = text(reference, "OrderID");
        String day = texts.date(date(reference, "ReferenceDate"));
        String all = dotted(number, day, joined(rest(reference)));
        if (label.equals("app.purchase.order")) {
            invoice.setPurchaseOrderReference(all);
        } else {
            invoice.setSalesOrderReference(all);
        }
    }

    private void delivery(Element delivery) {
        if (delivery == null) {
            return;
        }
        invoice.setDeliveryNoteReference(orNull(text(delivery, "DeliveryID")));
        Element period = child(delivery, "Period");
        if (period != null) {
            invoice.setInvoicingPeriod(new PhloxInvoicingPeriod()
                .setStartDate(date(period, "FromDate")).setEndDate(date(period, "ToDate")));
        }
        Element address = child(delivery, "Address");
        PhloxDeliveryInformation information = new PhloxDeliveryInformation()
            .setActualDeliveryDate(date(delivery, "Date"))
            .setPartyName(orNull(text(address, "Name")))
            .setPostalAddress(address(address));
        if (!information.isEmpty()) {
            invoice.setDeliveryInformation(information);
        }
        List<Entry> left = new ArrayList<>(rest(address));
        left.addAll(rest(delivery));
        note(invoice, texts.field("Delivery"), joined(left));
    }

    // ---- Lines ----

    private void lines() {
        int index = 0;
        List<Element> lists = children(child(root, "Details"), "ItemList");
        for (Element list : lists) {
            note(invoice, "", text(list, "HeaderDescription"));
            for (Element item : children(list, "ListLineItem")) {
                index++;
                String position = text(item, "PositionNumber");
                invoice.lines().add(line(item, position.isEmpty() ? Integer.toString(index) : position));
            }
            note(invoice, "", text(list, "FooterDescription"));
        }
    }

    private PhloxInvoiceLine line(Element item, String position) {
        PhloxInvoiceLine line = new PhloxInvoiceLine().setID(position).setItem(new PhloxItem());
        List<String> descriptions = children(item, "Description").stream().map(this::own)
            .filter(text -> !text.isEmpty()).toList();
        if (!descriptions.isEmpty()) {
            line.getItem().setName(descriptions.getFirst())
                .setDescription(orNull(String.join(" · ", descriptions.subList(1, descriptions.size()))));
        }
        articleNumbers(line.getItem(), item);
        line.setQuantity(number(item, "Quantity")).setQuantityUnit(orNull(attribute(child(item, "Quantity"), "Unit")));
        PhloxPriceDetails price = new PhloxPriceDetails().setNetPrice(number(item, "UnitPrice"));
        BigDecimal base = NationalFormat.decimal(NationalFormat.attribute(child(item, "UnitPrice"), "BaseQuantity"));
        if (base != null) {
            attribute(child(item, "UnitPrice"), "BaseQuantity");
            price.setBaseQuantity(base).setBaseQuantityUnit(line.getQuantityUnit());
        }
        line.setPrice(price).setNetAmount(number(item, "LineItemAmount"));
        line.setLineVat(vat(item, line.getNetAmount()));
        Element changes = child(item, "ReductionAndSurchargeListLineItemDetails");
        children(changes, "ReductionListLineItem").forEach(change -> line.allowances().add(new PhloxLineAllowance()
            .setBaseAmount(number(change, "BaseAmount")).setPercentage(number(change, "Percentage"))
            .setAmount(amount(change)).setReason(reason(change))));
        children(changes, "SurchargeListLineItem").forEach(change -> line.charges().add(new PhloxLineCharge()
            .setBaseAmount(number(change, "BaseAmount")).setPercentage(number(change, "Percentage"))
            .setAmount(amount(change)).setReason(reason(change))));
        for (Element tax : children(changes, "OtherVATableTaxListLineItem")) {
            line.charges().add(new PhloxLineCharge()
                .setBaseAmount(baseOfTax(tax)).setPercentage(percentOfTax(tax)).setAmount(amountOfTax(tax))
                .setNonVatTaxTypeCode(orNull(text(tax, "TaxID"))).setReason(reason(tax)));
        }
        Element delivery = child(item, "Delivery");
        Element period = child(delivery, "Period");
        if (period != null) {
            line.setPeriod(new PhloxInvoicingPeriod().setStartDate(date(period, "FromDate")).setEndDate(date(period, "ToDate")));
        }
        for (String name : List.of("InvoiceRecipientsOrderReference", "BillersOrderReference")) {
            Element order = child(item, name);
            if (order != null) {
                attributes(line, List.of(new Entry(texts.field(name), dotted(text(order, "OrderID"),
                    texts.date(date(order, "ReferenceDate")), joined(rest(order))))));
            }
        }
        List<Element> classes = new ArrayList<>(children(item, "Classification"));
        classes.addAll(children(child(item, "AdditionalInformation"), "Classification"));
        classes.forEach(element -> line.getItem().classifications().add(new PhloxItemClassification()
            .setCode(own(element)).setListID(orNull(attribute(element, "ClassificationSchema")))));
        for (Element information : children(item, "AdditionalInformation")) {
            String key = attribute(information, "Key");
            // From 5.0 on each is a value with a key, before that one element holds fields of its own.
            attributes(line, key.isEmpty() ? rest(information) : List.of(new Entry(key, own(information))));
        }
        attributes(line, rest(item));
        return line;
    }

    private void articleNumbers(PhloxItem item, Element line) {
        for (Element number : children(line, "ArticleNumber")) {
            String kind = attribute(number, "ArticleNumberType");
            String value = own(number);
            if (kind.equals("BillersArticleNumber") && item.getSellerItemID() == null) {
                item.setSellerItemID(value);
            } else if (kind.equals("InvoiceRecipientsArticleNumber") && item.getBuyerItemID() == null) {
                item.setBuyerItemID(value);
            } else {
                item.attributes().add(new com.helger.phlox.api.model.PhloxItemAttribute(
                    kind.isEmpty() ? texts.field("ArticleNumber") : texts.field(kind), value));
            }
        }
    }

    /** {@code TaxItem}, or in version 4 a rate or a reason for none. */
    private PhloxLineVat vat(Element item, BigDecimal lineAmount) {
        Element tax = child(item, "TaxItem");
        if (tax != null) {
            if (same(NationalFormat.decimal(NationalFormat.text(tax, "TaxableAmount")), lineAmount)) {
                number(tax, "TaxableAmount");
            }
            return new PhloxLineVat().setRate(number(tax, "TaxPercent"))
                .setCategoryCode(orNull(attribute(child(tax, "TaxPercent"), "TaxCategoryCode")));
        }
        return new PhloxLineVat().setRate(number(item, "VATRate"))
            .setCategoryCode(orNull(attribute(child(item, "VATRate"), "TaxCode")));
    }

    private BigDecimal amount(Element change) {
        BigDecimal amount = number(change, "Amount");
        if (amount != null) {
            return amount;
        }
        BigDecimal base = NationalFormat.decimal(NationalFormat.text(change, "BaseAmount"));
        BigDecimal percent = NationalFormat.decimal(NationalFormat.text(change, "Percentage"));
        return base == null || percent == null ? null
            : base.multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private String reason(Element change) {
        return orNull(dotted(text(change, "Comment"), joined(rest(change))));
    }

    private BigDecimal baseOfTax(Element tax) {
        BigDecimal base = number(tax, "TaxableAmount");
        return base == null ? number(tax, "BaseAmount") : base;
    }

    private BigDecimal percentOfTax(Element tax) {
        BigDecimal percent = number(tax, "TaxPercent");
        return percent == null ? number(tax, "Percentage") : percent;
    }

    private BigDecimal amountOfTax(Element tax) {
        BigDecimal amount = number(tax, "TaxAmount");
        return amount == null ? number(tax, "Amount") : amount;
    }

    // ---- Allowances, charges and taxes ----

    private void adjustments(Element details) {
        for (Element change : children(details, "Reduction")) {
            PhloxLineVat vat = vatOfChange(change);
            invoice.documentAllowances().add(new PhloxDocumentAllowance()
                .setBaseAmount(number(change, "BaseAmount")).setPercentage(number(change, "Percentage"))
                .setAmount(amount(change)).setVatRate(vat.getRate()).setVatCategoryCode(vat.getCategoryCode())
                .setReason(reason(change)));
        }
        List<Element> charges = new ArrayList<>(children(details, "Surcharge"));
        charges.addAll(children(details, "OtherVATableTax"));
        for (Element change : charges) {
            boolean tax = "OtherVATableTax".equals(change.getLocalName());
            PhloxLineVat vat = tax && !has(change, "VATRate") ? new PhloxLineVat() : vatOfChange(change);
            invoice.documentCharges().add(new PhloxDocumentCharge()
                .setBaseAmount(tax ? baseOfTax(change) : number(change, "BaseAmount"))
                .setPercentage(tax ? percentOfTax(change) : number(change, "Percentage"))
                .setAmount(tax ? amountOfTax(change) : amount(change))
                .setVatRate(vat.getRate()).setVatCategoryCode(vat.getCategoryCode())
                .setNonVatTaxCode(tax ? orNull(text(change, "TaxID")) : null)
                .setReason(reason(change)));
        }
    }

    private PhloxLineVat vatOfChange(Element change) {
        return vat(change, NationalFormat.decimal(NationalFormat.text(change, "BaseAmount")));
    }

    private void taxes(Element tax) {
        List<Element> items = new ArrayList<>(children(tax, "TaxItem"));
        items.addAll(children(child(tax, "VAT"), "VATItem"));
        BigDecimal inOtherCurrency = null;
        for (Element item : items) {
            boolean old = "VATItem".equals(item.getLocalName());
            Element rate = child(item, old ? "VATRate" : "TaxPercent");
            String category = attribute(rate, old ? "TaxCode" : "TaxCategoryCode");
            PhloxVatBreakdown breakdown = new PhloxVatBreakdown()
                .setTaxableAmount(number(item, old ? "TaxedAmount" : "TaxableAmount"))
                .setTaxAmount(number(item, old ? "Amount" : "TaxAmount"))
                .setRate(number(item, old ? "VATRate" : "TaxPercent"))
                .setCategoryCode(category.isEmpty() ? texts.common("vat") : category);
            Element accounting = child(item, "AccountingCurrencyAmount");
            // One amount has a row of its own; several are listed with the rate they belong to.
            if (accounting != null && items.size() == 1) {
                inOtherCurrency = number(item, "AccountingCurrencyAmount");
                invoice.setVatAccountingCurrency(attribute(accounting, "Currency"));
            }
            breakdown.setExemptionReason(orNull(dotted(text(item, "Comment"), text(item, "TaxExemption"), joined(rest(item)))));
            invoice.vatBreakdowns().add(breakdown);
        }
        PhloxDocumentTotals totals = new PhloxDocumentTotals().setTaxTotalAccountingCurrency(inOtherCurrency);
        for (Element other : children(tax, "OtherTax")) {
            BigDecimal amount = amountOfTax(other);
            totals.thirdPartyCharges().add(new PhloxThirdPartyCharge().setAmount(amount).setSpecification(reason(other)));
        }
        if (!totals.thirdPartyCharges().isEmpty()) {
            labels.put("BG-34", texts.field("OtherTax"));
        }
        invoice.setDocumentTotals(totals);
    }

    private void totals() {
        BigDecimal lines = sum(invoice.lines().stream().map(PhloxInvoiceLine::getNetAmount));
        BigDecimal reductions = nullIfZero(sum(invoice.documentAllowances().stream().map(PhloxDocumentAllowance::getAmount)));
        BigDecimal surcharges = nullIfZero(sum(invoice.documentCharges().stream().map(PhloxDocumentCharge::getAmount)));
        BigDecimal taxable = sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxableAmount));
        PhloxDocumentTotals totals = invoice.getDocumentTotals()
            .setLineNetTotal(lines).setAllowanceTotal(reductions).setChargeTotal(surcharges)
            .setTaxExclusiveTotal(taxable != null || lines == null ? taxable
                : lines.subtract(zeroIfNull(reductions)).add(zeroIfNull(surcharges)))
            .setTaxTotal(sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxAmount)))
            .setTaxInclusiveTotal(number(root, "TotalGrossAmount"))
            .setRoundingAmount(number(root, "RoundingAmount"))
            .setPayableAmount(number(root, "PayableAmount"));
        BigDecimal paid = number(root, "PrepaidAmount");
        // Amounts below the line change what is to be paid and not the total: less as a payment does, more as a charge.
        for (Element item : children(child(root, "Details"), "BelowTheLineItem")) {
            BigDecimal amount = number(item, "LineItemAmount");
            note(invoice, texts.field("BelowTheLineItem"), dotted(text(item, "Description"),
                texts.money(amount, invoice.getCurrency()), joined(rest(item))));
            if (amount != null && amount.signum() < 0) {
                labels.put("app.paid", joined(" + ", has(root, "PrepaidAmount") ? texts.common("paid") : "",
                    texts.field("BelowTheLineItem")));
                paid = zeroIfNull(paid).subtract(amount);
            } else if (amount != null && amount.signum() > 0) {
                labels.put("BG-34", joined(" + ", has(root, "Tax", "OtherTax") ? texts.field("OtherTax") : "",
                    texts.field("BelowTheLineItem")));
                totals.thirdPartyCharges().add(new PhloxThirdPartyCharge().setAmount(amount));
            }
        }
        totals.setPrepaidAmount(paid);
    }

    // ---- Payment ----

    private void payment() {
        Element method = child(root, "PaymentMethod");
        Element conditions = child(root, "PaymentConditions");
        if (method != null) {
            PhloxPaymentInstructions payment = new PhloxPaymentInstructions();
            means(payment, method);
            String comment = text(method, "Comment");
            payment.setPaymentMeansText(orNull(comment));
            terms(payment.additionalTerms(), rest(method));
            invoice.setPaymentInstructions(payment);
        }
        if (conditions != null) {
            invoice.setPaymentDueDate(date(conditions, "DueDate"));
            PhloxPaymentTerms terms = new PhloxPaymentTerms();
            List<Entry> more = new ArrayList<>();
            for (Element discount : children(conditions, "Discount")) {
                terms.earlyDiscounts().add(new PhloxEarlyPaymentDiscount()
                    .setEndDate(date(discount, "PaymentDate")).setPercentage(number(discount, "Percentage"))
                    .setAmount(number(discount, "Amount")));
                more.addAll(rest(discount));
            }
            String comment = text(conditions, "Comment");
            more.addAll(rest(conditions));
            terms.setText(orNull(joined("\n", comment, joined(more))));
            invoice.paymentTerms().add(terms);
        }
    }

    private void means(PhloxPaymentInstructions payment, Element method) {
        Element transfer = child(method, "UniversalBankTransaction");
        Element sepa = child(method, "SEPADirectDebit");
        Element card = child(method, "PaymentCard");
        if (transfer != null) {
            payment.setPaymentMeansCode("30");
            Element reference = child(transfer, "PaymentReference");
            payment.setRemittanceInformation(orNull(own(reference)));
            for (Element account : children(transfer, "BeneficiaryAccount")) {
                String iban = text(account, "IBAN");
                payment.creditTransfers().add(new PhloxCreditTransfer()
                    .setAccountIdentifier(iban.isEmpty() ? text(account, "BankAccountNr") : iban)
                    .setAccountName(orNull(text(account, "BankAccountOwner")))
                    .setServiceProviderID(orNull(text(account, "BIC"))));
                terms(payment.additionalTerms(), rest(account));
            }
            terms(payment.additionalTerms(), rest(transfer));
        } else if (sepa != null) {
            payment.setPaymentMeansCode("59").setDirectDebit(new PhloxDirectDebit()
                .setMandateReferenceID(orNull(text(sepa, "MandateReference")))
                .setBankAssignedCreditorID(orNull(text(sepa, "CreditorID")))
                .setDebitedAccountID(orNull(text(sepa, "IBAN"))));
            terms(payment.additionalTerms(), rest(sepa));
        } else if (card != null) {
            payment.setPaymentMeansCode("48").setPaymentCard(new PhloxPaymentCard()
                .setPan(text(card, "PrimaryAccountNumber")).setHolderName(orNull(text(card, "CardHolderName"))));
        } else {
            for (String name : List.of("NoPayment", "DirectDebit", "OtherPayment")) {
                if (has(method, name)) {
                    leaveOut(child(method, name));
                    payment.setPaymentMeansCode(texts.field(name));
                }
            }
        }
    }
}

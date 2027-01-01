package com.facturxutils.core;

import com.helger.phlox.api.model.PhloxBuyer;
import com.helger.phlox.api.model.PhloxContact;
import com.helger.phlox.api.model.PhloxCreditTransfer;
import com.helger.phlox.api.model.PhloxDeliveryInformation;
import com.helger.phlox.api.model.PhloxDocumentTotals;
import com.helger.phlox.api.model.PhloxInvoice;
import com.helger.phlox.api.model.PhloxInvoiceLine;
import com.helger.phlox.api.model.PhloxInvoicingPeriod;
import com.helger.phlox.api.model.PhloxItem;
import com.helger.phlox.api.model.PhloxItemAttribute;
import com.helger.phlox.api.model.PhloxLineVat;
import com.helger.phlox.api.model.PhloxPaymentInstructions;
import com.helger.phlox.api.model.PhloxPaymentTerms;
import com.helger.phlox.api.model.PhloxPostalAddress;
import com.helger.phlox.api.model.PhloxPriceDetails;
import com.helger.phlox.api.model.PhloxProcessControl;
import com.helger.phlox.api.model.PhloxSeller;
import com.helger.phlox.api.model.PhloxThirdPartyCharge;
import com.helger.phlox.api.model.PhloxVatBreakdown;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.w3c.dom.Element;

/** The pages of a KSeF invoice in the structures FA(3) and FA(2). */
final class KsefPages extends NationalPageReader {
    /** Each net amount with its VAT amount, in the order of the schema. */
    private static final List<String[]> TAXES = List.of(new String[] {"P_13_1", "P_14_1"}, new String[] {"P_13_2", "P_14_2"},
        new String[] {"P_13_3", "P_14_3"}, new String[] {"P_13_4", "P_14_4"}, new String[] {"P_13_5", "P_14_5"},
        new String[] {"P_13_6_1"}, new String[] {"P_13_6_2"}, new String[] {"P_13_6_3"}, new String[] {"P_13_7"},
        new String[] {"P_13_8"}, new String[] {"P_13_9"}, new String[] {"P_13_10"}, new String[] {"P_13_11"});
    /** Fields that say a thing does not apply. They must be there, and say nothing to a reader. */
    private static final Set<String> NOT_APPLICABLE = Set.of("P_19N", "P_22N", "P_PMarzyN");

    private final Element root;
    private final Element body;
    private final PhloxInvoice invoice = new PhloxInvoice();
    private final Map<String, String> labels = new HashMap<>();

    KsefPages(Element root, NationalPageTexts texts) {
        super(texts);
        this.root = root;
        this.body = child(root, "Fa");
    }

    @Override
    Set<String> flags() {
        return Set.of("JST", "GV", "BrakID", "RolaInna", "P_16", "P_17", "P_18", "P_18A", "P_19", "P_22", "P_42_5", "P_23",
            "P_PMarzy", "P_PMarzy_2", "P_PMarzy_3_1", "P_PMarzy_3_2", "P_PMarzy_3_3", "NrKSeF", "NrKSeFN", "NrKSeFZN",
            "FP", "TP", "ZwrotAkcyzy", "P_12_Zal_15", "P_12Z_Zal_15", "StanPrzed", "StanPrzedZ", "Zaplacono",
            "PlatnoscInna", "TransportInny", "LadunekInny", "PodmiotPosredniczacy");
    }

    @Override
    Set<String> groups() {
        return Set.of("Fa", "Stopka", "Zalacznik", "BlokDanych", "WarunkiTransakcji");
    }

    List<NationalPage> read(String profileName) {
        String kind = text(body, "RodzajFaktury");
        invoice.setNumber(text(body, "P_2")).setIssueDate(date(body, "P_1"))
            .setTypeCode(texts.value("RodzajFaktury", kind)).setCurrency(text(body, "KodWaluty"))
            .setProcessControl(new PhloxProcessControl().setSpecificationIdentifier(profileName));
        leaveOut(child(root, "Naglowek", "KodFormularza"));
        leaveOut(child(root, "Naglowek", "WariantFormularza"));
        Element annotations = child(body, "Adnotacje");
        for (String group : List.of("Zwolnienie", "NoweSrodkiTransportu", "PMarzy")) {
            NOT_APPLICABLE.forEach(name -> leaveOut(child(annotations, group, name)));
        }
        seller(child(root, "Podmiot1"));
        buyer(child(root, "Podmiot2"));
        supplyDate(kind);
        references();
        children(body, "FaWiersz").forEach(line -> invoice.lines().add(line(line, "")));
        for (Element line : children(child(body, "Zamowienie"), "ZamowienieWiersz")) {
            PhloxInvoiceLine ordered = line(line, "Z");
            ordered.getItem().attributes().addFirst(new PhloxItemAttribute(texts.field("Zamowienie"), texts.common("yes")));
            invoice.lines().add(ordered);
        }
        descriptions();
        totals();
        payment();
        for (Element information : children(child(root, "Stopka"), "Informacje")) {
            note(invoice, "", text(information, "StopkaFaktury"));
        }
        notes(invoice, body);
        for (String name : List.of("Podmiot3", "PodmiotUpowazniony", "Stopka", "Zalacznik", "Naglowek")) {
            for (Element element : children(root, name)) {
                if (groups().contains(name)) {
                    attachmentTables(element);
                    notes(invoice, element);
                } else {
                    note(invoice, texts.field(name), joined(rest(element)));
                }
            }
        }
        notes(invoice, root);
        return List.of(new NationalPage(invoice, labels));
    }

    // ---- Parties ----

    private void seller(Element party) {
        Element numbers = child(party, "DaneIdentyfikacyjne");
        PhloxSeller seller = new PhloxSeller().setName(text(numbers, "Nazwa"))
            .setVatIdentifier(orNull(text(party, "PrefiksPodatnika") + text(numbers, "NIP")))
            .setPostalAddress(address(child(party, "Adres"))).setContact(contact(party));
        terms(seller.additionalTerms(), partyRest(party));
        invoice.setSeller(seller);
    }

    private void buyer(Element party) {
        Element numbers = child(party, "DaneIdentyfikacyjne");
        PhloxBuyer buyer = new PhloxBuyer().setName(text(numbers, "Nazwa"))
            .setVatIdentifier(orNull(text(numbers, "NIP") + text(numbers, "KodUE") + text(numbers, "NrVatUE")))
            .setPostalAddress(address(child(party, "Adres"))).setContact(contact(party));
        terms(buyer.additionalTerms(), partyRest(party));
        invoice.setBuyer(buyer);
    }

    private List<Entry> partyRest(Element party) {
        List<Entry> entries = new ArrayList<>(rest(child(party, "DaneIdentyfikacyjne")));
        entries.addAll(rest(child(party, "Adres")));
        entries.addAll(rest(party));
        return entries;
    }

    private PhloxPostalAddress address(Element address) {
        return address == null ? null : new PhloxPostalAddress().setLine1(orNull(text(address, "AdresL1")))
            .setLine2(orNull(text(address, "AdresL2"))).setCountryCode(text(address, "KodKraju"));
    }

    private PhloxContact contact(Element party) {
        Element contact = child(party, "DaneKontaktowe");
        PhloxContact result = new PhloxContact().setTelephone(orNull(text(contact, "Telefon")))
            .setEmail(orNull(text(contact, "Email")));
        return result.isEmpty() ? null : result;
    }

    // ---- Dates and references ----

    /** P_6 is the day of the supply, and in an invoice for a prepayment the day the payment came. */
    private void supplyDate(String kind) {
        Element period = child(body, "OkresFa");
        if (period != null) {
            invoice.setInvoicingPeriod(new PhloxInvoicingPeriod()
                .setStartDate(date(period, "P_6_Od")).setEndDate(date(period, "P_6_Do")));
        }
        if (has(body, "P_6")) {
            if (kind.endsWith("ZAL")) {
                term(invoice.additionalTerms(), texts.field("P_6_ZAL"), texts.date(date(body, "P_6")));
            } else {
                invoice.setDeliveryInformation(new PhloxDeliveryInformation().setActualDeliveryDate(date(body, "P_6")));
            }
        }
    }

    private void references() {
        for (Element corrected : children(body, "DaneFaKorygowanej")) {
            leaveOut(child(corrected, "NrKSeF"));
            reference(corrected, text(corrected, "NrFaKorygowanej"), "DataWystFaKorygowanej", text(corrected, "NrKSeFFaKorygowanej"));
        }
        for (Element prepaid : children(body, "FakturaZaliczkowa")) {
            reference(prepaid, text(prepaid, "NrFaZaliczkowej"), "", text(prepaid, "NrKSeFFaZaliczkowej"));
        }
        Element conditions = child(body, "WarunkiTransakcji");
        children(conditions, "Umowy").forEach(contract ->
            reference(contract, text(contract, "NrUmowy"), "DataUmowy", ""));
        children(conditions, "Zamowienia").forEach(order ->
            reference(order, text(order, "NrZamowienia"), "DataZamowienia", ""));
        children(body, "WZ").forEach(document -> term(invoice.additionalTerms(), texts.field("WZ"), own(document)));
        term(invoice.additionalTerms(), texts.field("P_1M"), text(body, "P_1M"));
    }

    private void reference(Element element, String number, String dateName, String ksefNumber) {
        term(invoice.additionalTerms(), texts.field(element.getLocalName()), dotted(number,
            dateName.isEmpty() ? "" : texts.date(date(element, dateName)),
            ksefNumber.isEmpty() ? "" : "KSeF " + ksefNumber, joined(rest(element))));
    }

    /** A free description may belong to one line, by its number. */
    private void descriptions() {
        for (Element description : children(body, "DodatkowyOpis")) {
            String number = text(description, "NrWiersza");
            String key = text(description, "Klucz");
            String value = text(description, "Wartosc");
            PhloxInvoiceLine line = invoice.lines().stream().filter(one -> number.equals(one.getID())).findFirst().orElse(null);
            if (!number.isEmpty() && line != null) {
                line.getItem().attributes().add(new PhloxItemAttribute(key, value));
            } else {
                note(invoice, number.isEmpty() ? key : texts.field("NrWiersza") + " " + number + ", " + key, value);
            }
        }
    }

    // ---- Lines ----

    /** A line of the invoice, or of the order a prepayment belongs to, whose fields end with {@code suffix}. */
    private PhloxInvoiceLine line(Element element, String suffix) {
        boolean order = !suffix.isEmpty();
        PhloxInvoiceLine line = new PhloxInvoiceLine().setID(text(element, order ? "NrWierszaZam" : "NrWierszaFa"))
            .setItem(new PhloxItem().setName(text(element, "P_7" + suffix)).setSellerItemID(orNull(text(element, "Indeks" + suffix))))
            .setQuantity(number(element, "P_8B" + suffix)).setQuantityUnit(orNull(text(element, "P_8A" + suffix)));
        BigDecimal price = number(element, "P_9A" + suffix);
        BigDecimal amount = number(element, order ? "P_11NettoZ" : "P_11");
        List<Entry> details = new ArrayList<>();
        // A seller may state prices with VAT only.
        if (!order && price == null && amount == null && has(element, "P_11A")) {
            price = number(element, "P_9B");
            amount = number(element, "P_11A");
            details.add(new Entry(texts.field("P_11A_only"), texts.common("yes")));
        }
        line.setPrice(new PhloxPriceDetails().setNetPrice(price)).setNetAmount(amount)
            .setLineVat(vat(element, "P_12" + suffix));
        String day = texts.date(date(element, "P_6A"));
        if (!day.isEmpty()) {
            details.add(new Entry(texts.field("P_6A"), day));
        }
        details.addAll(rest(element));
        attributes(line, details);
        return line;
    }

    /** The rate is a number, or a word such as zw where there is none. */
    private PhloxLineVat vat(Element element, String name) {
        BigDecimal rate = number(element, name);
        if (rate == null && has(element, name + "_XII")) {
            rate = number(element, name + "_XII");
        }
        return new PhloxLineVat().setRate(rate).setCategoryCode(rate == null ? orNull(text(element, name)) : null);
    }

    // ---- Totals ----

    private void totals() {
        List<BigDecimal> inZloty = new ArrayList<>();
        String lastConverted = "";
        for (String[] fields : TAXES) {
            if (!has(body, fields[0]) && (fields.length == 1 || !has(body, fields[1]))) {
                continue;
            }
            invoice.vatBreakdowns().add(new PhloxVatBreakdown().setCategoryCode(texts.field(fields[0]))
                .setTaxableAmount(number(body, fields[0])).setTaxAmount(fields.length == 1 ? null : number(body, fields[1])));
            BigDecimal converted = fields.length == 1 ? null
                : NationalFormat.decimal(NationalFormat.text(body, fields[1] + "W"));
            if (converted != null) {
                inZloty.add(converted);
                lastConverted = fields[1] + "W";
            }
        }
        if (!inZloty.isEmpty()) {
            invoice.setVatAccountingCurrency("PLN");
        }
        // The page shows the sum. Several amounts are listed one by one as well.
        if (inZloty.size() == 1) {
            number(body, lastConverted);
        }
        BigDecimal total = number(body, "P_15");
        PhloxDocumentTotals totals = new PhloxDocumentTotals()
            .setLineNetTotal(lineTotal())
            .setTaxExclusiveTotal(sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxableAmount)))
            .setTaxTotal(sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxAmount)))
            .setTaxTotalAccountingCurrency(sum(inZloty.stream()))
            .setTaxInclusiveTotal(total);
        invoice.setDocumentTotals(totals);

        Element settlement = child(body, "Rozliczenie");
        for (Element charge : children(settlement, "Obciazenia")) {
            totals.thirdPartyCharges().add(new PhloxThirdPartyCharge()
                .setAmount(number(charge, "Kwota")).setSpecification(text(charge, "Powod")));
        }
        sumIfSame(settlement, "SumaObciazen", "Obciazenia");
        if (!totals.thirdPartyCharges().isEmpty()) {
            labels.put("BG-34", texts.field("Obciazenia"));
        }
        List<Element> deductions = children(settlement, "Odliczenia");
        BigDecimal deducted = sum(deductions.stream().map(one -> NationalFormat.decimal(NationalFormat.text(one, "Kwota"))));
        for (Element deduction : deductions) {
            note(invoice, texts.field("Odliczenia"), dotted(text(deduction, "Powod"),
                texts.money(number(deduction, "Kwota"), invoice.getCurrency())));
        }
        sumIfSame(settlement, "SumaOdliczen", "Odliczenia");
        BigDecimal paid = KsefSupport.paid(body);
        if (paid == null) {
            number(settlement, "DoZaplaty");
        }
        labels.put("app.paid", joined(" + ", deducted == null ? "" : texts.field("Odliczenia"),
            paid == null ? "" : texts.common("paid")));
        BigDecimal off = zeroIfNull(deducted).add(zeroIfNull(paid));
        totals.setPrepaidAmount(off.signum() > 0 ? off : null);
        totals.setPayableAmount(KsefSupport.due(body));
    }

    /** A stated sum that is the sum of its parts says nothing new. Any other one is listed. */
    private void sumIfSame(Element settlement, String sumName, String partName) {
        BigDecimal parts = sum(children(settlement, partName).stream()
            .map(part -> NationalFormat.decimal(NationalFormat.text(part, "Kwota"))));
        if (same(parts, NationalFormat.decimal(NationalFormat.text(settlement, sumName)))) {
            number(settlement, sumName);
        }
    }

    /** The lines of the invoice, when all state a net amount and none shows the state before a correction. */
    private BigDecimal lineTotal() {
        List<Element> lines = children(body, "FaWiersz");
        return lines.isEmpty() || lines.stream().anyMatch(line -> !has(line, "P_11") || has(line, "StanPrzed")) ? null
            : sum(lines.stream().map(line -> NationalFormat.decimal(NationalFormat.text(line, "P_11"))));
    }

    // ---- Payment ----

    private void payment() {
        Element element = child(body, "Platnosc");
        if (element == null) {
            return;
        }
        PhloxPaymentInstructions payment = new PhloxPaymentInstructions();
        String form = text(element, "FormaPlatnosci");
        String other = text(element, "OpisPlatnosci");
        leaveOut(child(element, "PlatnoscInna"));
        payment.setPaymentMeansCode(orNull(dotted(form.isEmpty() ? "" : texts.value("FormaPlatnosci", form), other)));
        for (Element account : children(element, "RachunekBankowy")) {
            payment.creditTransfers().add(account(account));
            terms(payment.additionalTerms(), rest(account));
        }
        List<String> terms = new ArrayList<>();
        for (Element part : children(element, "ZaplataCzesciowa")) {
            BigDecimal amount = number(part, "KwotaZaplatyCzesciowej");
            term(payment.additionalTerms(), texts.field("ZaplataCzesciowa"), dotted(texts.money(amount, invoice.getCurrency()),
                texts.date(date(part, "DataZaplatyCzesciowej")), joined(rest(part))));
        }
        String day = texts.date(date(element, "DataZaplaty"));
        if (!day.isEmpty()) {
            term(payment.additionalTerms(), texts.field("DataZaplaty"), day);
        }
        List<Element> deadlines = children(element, "TerminPlatnosci");
        for (Element deadline : deadlines) {
            if (deadlines.size() == 1) {
                invoice.setPaymentDueDate(date(deadline, "Termin"));
            }
            Element described = child(deadline, "TerminOpis");
            // FA(3) has three fields here and FA(2) one text.
            String words = has(described, "Ilosc") ? joined(" ", text(described, "Ilosc"), text(described, "Jednostka"),
                text(described, "ZdarzeniePoczatkowe")) : own(described);
            String line = dotted(texts.date(date(deadline, "Termin")), words, joined(rest(deadline)));
            if (deadlines.size() > 1 || !words.isEmpty()) {
                terms.add(line);
            }
        }
        Element discount = child(element, "Skonto");
        if (discount != null) {
            terms.add(texts.field("Skonto") + ": " + dotted(text(discount, "WysokoscSkonta"), text(discount, "WarunkiSkonta")));
        }
        terms(payment.additionalTerms(), rest(element));
        invoice.setPaymentInstructions(payment);
        if (!terms.isEmpty()) {
            invoice.paymentTerms().add(new PhloxPaymentTerms().setText(String.join("\n", terms)));
        }
    }

    private PhloxCreditTransfer account(Element account) {
        String bic = text(account, "SWIFT");
        return new PhloxCreditTransfer().setAccountIdentifier(text(account, "NrRB")).setServiceProviderID(orNull(bic));
    }

    // ---- Attachment ----

    /** A table of the attachment becomes one note, a row to a line. */
    private void attachmentTables(Element attachment) {
        for (Element block : children(attachment, "BlokDanych")) {
            note(invoice, texts.field("Zalacznik"), text(block, "ZNaglowek"));
            children(block, "MetaDane").forEach(data -> note(invoice, text(data, "ZKlucz"), text(data, "ZWartosc")));
            children(child(block, "Tekst"), "Akapit").forEach(paragraph -> note(invoice, "", own(paragraph)));
            for (Element table : children(block, "Tabela")) {
                List<String> rows = new ArrayList<>();
                children(table, "TMetaDane").forEach(data -> rows.add(text(data, "TKlucz") + ": " + text(data, "TWartosc")));
                rows.add(text(table, "Opis"));
                rows.add(row(children(child(table, "TNaglowek"), "Kol").stream().map(column -> {
                    attribute(column, "Typ");
                    return text(column, "NKom");
                }).toList()));
                children(table, "Wiersz").forEach(row -> rows.add(row(children(row, "WKom").stream().map(this::own).toList())));
                children(table, "Suma").forEach(row -> rows.add(row(children(row, "SKom").stream().map(this::own).toList())));
                note(invoice, "", String.join("\n", rows.stream().filter(row -> !row.isEmpty()).toList()));
            }
        }
    }

    private static String row(List<String> cells) {
        return String.join(" | ", cells);
    }
}

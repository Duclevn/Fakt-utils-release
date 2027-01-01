package com.facturxutils.core.internal;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Totals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.w3c.dom.Element;

/**
 * Writes a {@link TestInvoice} in the structure FA(3) of KSeF. Poland has no credit note: a correcting invoice (KOR)
 * states the difference, here the whole invoice with the sign turned around.
 */
public final class KsefWriter extends XmlWriter {
    private static final int PAYMENT_DAYS = 30;
    /** The example of the IBAN registry, without its country. It belongs to nobody. */
    private static final String EXAMPLE_ACCOUNT = "61109010140000071219812874";
    /** The schema takes no earlier day of creation. */
    private static final LocalDate FIRST_CREATION_DAY = LocalDate.of(2025, 9, 1);
    /** Each field of a net amount with its VAT amount and its rate, in the order of the schema. */
    private static final List<String[]> NET_FIELDS = List.of(new String[] {"23", "P_13_1", "P_14_1"},
        new String[] {"8", "P_13_2", "P_14_2"}, new String[] {"5", "P_13_3", "P_14_3"}, new String[] {"0", "P_13_6_1", ""});

    private final TestInvoice invoice;
    private int lineNumber;

    private KsefWriter(TestInvoice invoice) {
        super(invoice.format().specification());
        this.invoice = invoice;
    }

    public static byte[] write(TestInvoice invoice) {
        return new KsefWriter(invoice).write();
    }

    private byte[] write() {
        Element root = root(invoice.format().specification(), "Faktura");
        Element heading = group(root, "Naglowek");
        Element form = text(heading, "KodFormularza", "FA");
        form.setAttribute("kodSystemowy", "FA (3)");
        form.setAttribute("wersjaSchemy", "1-0E");
        text(heading, "WariantFormularza", "3");
        LocalDate created = invoice.issueDate().isBefore(FIRST_CREATION_DAY) ? FIRST_CREATION_DAY : invoice.issueDate();
        text(heading, "DataWytworzeniaFa", created + "T00:00:00Z");
        text(heading, "SystemInfo", "Fakt-utils");
        party(group(root, "Podmiot1"), invoice.country().seller());
        Element buyer = group(root, "Podmiot2");
        party(buyer, invoice.country().buyer());
        // Neither a unit of a local authority nor a member of a VAT group.
        text(buyer, "JST", "2");
        text(buyer, "GV", "2");
        body(group(root, "Fa"));
        return bytes();
    }

    private void party(Element party, Company company) {
        Element numbers = group(party, "DaneIdentyfikacyjne");
        text(numbers, "NIP", company.legalId());
        text(numbers, "Nazwa", company.name());
        Element address = group(party, "Adres");
        text(address, "KodKraju", invoice.country().code());
        text(address, "AdresL1", company.street());
        text(address, "AdresL2", company.postalCode() + " " + company.city());
    }

    private void body(Element body) {
        Totals totals = invoice.totals();
        text(body, "KodWaluty", invoice.country().currency());
        text(body, "P_1", invoice.issueDate().toString());
        text(body, "P_2", invoice.number());
        if (!invoice.creditNote()) {
            text(body, "P_6", invoice.issueDate().toString());
        }
        for (String[] fields : NET_FIELDS) {
            totals.vat().stream().filter(vat -> vat.rate().compareTo(new BigDecimal(fields[0])) == 0).forEach(vat -> {
                amount(body, fields[1], signed(vat.taxable()));
                if (!fields[2].isEmpty()) {
                    amount(body, fields[2], signed(vat.tax()));
                }
            });
        }
        amount(body, "P_15", signed(totals.total()));
        notes(group(body, "Adnotacje"));
        text(body, "RodzajFaktury", invoice.format().typeCode(invoice.creditNote()));
        if (invoice.creditNote()) {
            text(body, "PrzyczynaKorekty", "Korekta testowa");
            Element corrected = group(body, "DaneFaKorygowanej");
            text(corrected, "DataWystFaKorygowanej", invoice.precedingDate().toString());
            text(corrected, "NrFaKorygowanej", invoice.precedingNumber());
            // The invoice it corrects was issued outside KSeF, so it has no KSeF number.
            text(corrected, "NrKSeFN", "1");
        }
        for (int index = 0; index < invoice.lines().size(); index++) {
            line(body, index);
        }
        invoice.adjustments().stream().filter(change -> change.line() == Adjustment.WHOLE_INVOICE)
            .forEach(change -> extraLine(body, change, change.vatRate()));
        if (!invoice.creditNote() && totals.due().signum() > 0) {
            Element payment = group(body, "Platnosc");
            text(group(payment, "TerminPlatnosci"), "Termin", invoice.issueDate().plusDays(PAYMENT_DAYS).toString());
            text(payment, "FormaPlatnosci", "6");
            text(group(payment, "RachunekBankowy"), "NrRB", EXAMPLE_ACCOUNT);
        }
    }

    /** None of the special procedures applies: no cash accounting, self-billing, reverse charge, exemption or margin. */
    private void notes(Element notes) {
        for (String name : List.of("P_16", "P_17", "P_18", "P_18A")) {
            text(notes, name, "2");
        }
        text(group(notes, "Zwolnienie"), "P_19N", "1");
        text(group(notes, "NoweSrodkiTransportu"), "P_22N", "1");
        text(notes, "P_23", "2");
        text(group(notes, "PMarzy"), "P_PMarzyN", "1");
    }

    /** A line has a field for discounts, but none for charges, which become lines of their own. */
    private void line(Element body, int index) {
        Line line = invoice.lines().get(index);
        List<Adjustment> own = invoice.adjustments().stream().filter(change -> change.line() == index).toList();
        BigDecimal discount = own.stream().filter(change -> !change.charge()).map(Adjustment::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        Element element = group(body, "FaWiersz");
        text(element, "NrWierszaFa", Integer.toString(++lineNumber));
        text(element, "P_7", line.description());
        text(element, "P_8A", "szt.");
        amount(element, "P_8B", signed(line.quantity()));
        amount(element, "P_9A", line.netPrice());
        if (discount.signum() > 0) {
            amount(element, "P_10", signed(discount));
        }
        amount(element, "P_11", signed(line.amount().subtract(discount)));
        text(element, "P_12", rate(line.vatRate()));
        own.stream().filter(Adjustment::charge).forEach(change -> extraLine(body, change, line.vatRate()));
    }

    private void extraLine(Element body, Adjustment change, BigDecimal vatRate) {
        BigDecimal amount = change.charge() ? change.amount() : change.amount().negate();
        Element element = group(body, "FaWiersz");
        text(element, "NrWierszaFa", Integer.toString(++lineNumber));
        text(element, "P_7", change.charge() ? "Freight service" : "Discount");
        text(element, "P_8A", "szt.");
        amount(element, "P_8B", signed(BigDecimal.ONE));
        amount(element, "P_9A", amount);
        amount(element, "P_11", signed(amount));
        text(element, "P_12", rate(vatRate));
    }

    /** 0 KR is the rate of zero within Poland. */
    private static String rate(BigDecimal rate) {
        return rate.signum() == 0 ? "0 KR" : rate.toPlainString();
    }

    private BigDecimal signed(BigDecimal value) {
        return invoice.creditNote() ? value.negate() : value;
    }
}

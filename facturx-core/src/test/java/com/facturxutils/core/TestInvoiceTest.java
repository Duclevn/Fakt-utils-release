package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Container;
import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Process;
import com.facturxutils.core.TestInvoice.Totals;
import com.facturxutils.core.internal.XmlSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class TestInvoiceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 8);
    private static final FacturxService SERVICE = new FacturxService();

    @TempDir
    Path folder;

    /**
     * Everything the form offers is clean under the rules it is made for: every country, format, type and process,
     * as it starts and with a discount and a charge on a line and on the whole invoice.
     */
    @Test
    void everyOfferedDocumentIsValid() throws Exception {
        List<String> problems = new ArrayList<>();
        for (LocalDate day : ReferenceDays.BOTH) {
            ReferenceDays.on(day, () -> checkEveryOfferedDocument(day, problems));
        }
        assertEquals(List.of(), problems);
    }

    private void checkEveryOfferedDocument(LocalDate day, List<String> problems) throws Exception {
        int count = 0;
        for (Country country : Country.values()) {
            for (Format format : country.formats()) {
                for (boolean creditNote : new boolean[] {false, true}) {
                    for (Process process : TestInvoice.processes(country, format, creditNote)) {
                        for (List<Adjustment> adjustments : List.of(List.<Adjustment>of(), allAdjustments(country))) {
                            TestInvoice invoice = new TestInvoice(country, format, process, creditNote,
                                "TEST-20261208-0631", DAY, "TEST-0000", DAY.minusDays(30), country.sampleLines(),
                                adjustments);
                            check(invoice, day + " " + country + " " + format + " " + process
                                + (creditNote ? " credit note " : " ") + adjustments.size(), problems);
                            count++;
                        }
                    }
                }
            }
        }
        assertEquals(226, count);
    }

    private void check(TestInvoice invoice, String name, List<String> problems) throws Exception {
        byte[] ubl = SERVICE.createTestInvoice(invoice);
        byte[] xml = ubl;
        ValidationReport report;
        Path checkedPdf = null;
        ValidationProfile profile = invoice.format().validationProfile();
        if (invoice.format().container() == Container.PDF) {
            Path pdf = folder.resolve("test.pdf");
            Files.write(pdf, SERVICE.convertToFacturx(ubl, folder));
            xml = SERVICE.extractPrimaryXml(pdf);
            report = SERVICE.validatePdf(pdf, profile);
            String expected = invoice.format() == Format.ZUGFERD_XRECHNUNG ? "XRechnung hybrid PDF" : null;
            if (expected != null && !expected.equals(SERVICE.openWithoutValidation(pdf).formatName())) {
                problems.add(name + ": opens as " + SERVICE.openWithoutValidation(pdf).formatName());
            }
            checkedPdf = pdf;
        } else {
            if (invoice.format().container() == Container.CII) {
                xml = SERVICE.convertUblToCiiContent(Path.of("test.xml"), ubl).xml();
            }
            report = SERVICE.validateXml(xml, "test.xml", profile);
        }
        for (String problem : ReferenceDays.problems(report, checkedPdf)) {
            problems.add(name + ": " + problem);
        }
        // The conversion must not lose or change what the form shows.
        InvoiceSummary summary = SERVICE.summarize(xml);
        Totals totals = invoice.totals();
        // A Polish correcting invoice states the difference, and an Italian credit note no payment.
        BigDecimal sign = new BigDecimal(invoice.format() == Format.KSEF && invoice.creditNote() ? -1 : 1);
        String payable = summary.duePayable().isEmpty() ? summary.grandTotal() : summary.duePayable();
        if (new BigDecimal(payable).compareTo(totals.due().multiply(sign)) != 0
            || new BigDecimal(summary.taxTotal()).compareTo(totals.tax().multiply(sign)) != 0
            || !summary.currency().equals(invoice.country().currency())
            || !summary.typeCode().startsWith(invoice.format().typeCode(invoice.creditNote()))) {
            problems.add(name + ": summary " + summary.typeCode() + " " + summary.currency() + " " + summary.taxTotal()
                + " " + summary.duePayable() + " instead of " + totals);
        }
        String text = new String(xml, StandardCharsets.UTF_8);
        // ebInterface, FatturaPA and KSeF state neither a process nor an address in the Peppol network.
        boolean national = invoice.process() == Process.NONE;
        List<String> values = new ArrayList<>(national ? List.of(invoice.number())
            : List.of(invoice.process().value(), invoice.format().specification(), invoice.number()));
        if (!summary.guidelineId().equals(invoice.format().specification())) {
            problems.add(name + ": specification " + summary.guidelineId());
        }
        for (Company company : List.of(invoice.country().seller(), invoice.country().buyer())) {
            values.addAll(List.of(company.name(), company.street()));
            // FatturaPA splits the country from the VAT number, and KSeF has the number only and the city in one line.
            if (invoice.format() == Format.KSEF) {
                values.add(company.postalCode() + " " + company.city());
            } else {
                values.addAll(List.of(company.city(), company.postalCode()));
            }
            if (!Set.of(Format.FATTURAPA, Format.KSEF).contains(invoice.format())) {
                values.add(company.vatId());
            }
            if (!national) {
                values.add(company.endpointId());
            }
            if (!company.legalId().isEmpty()) {
                values.add(company.legalId());
            }
        }
        for (String value : values) {
            if (!text.contains(">" + value + "<")) {
                problems.add(name + ": without " + value);
            }
        }
    }

    @Test
    void totalsRoundPerRate() {
        Totals totals = Totals.of(Country.FRANCE.sampleLines(), allAdjustments(Country.FRANCE), false);

        assertEquals(List.of(new BigDecimal("893.32"), new BigDecimal("124.50")), totals.lineAmounts());
        assertEquals(new BigDecimal("982.92"), totals.net());
        assertEquals(new BigDecimal("176.33"), totals.tax());
        assertEquals(new BigDecimal("1159.25"), totals.total());
        assertEquals(new BigDecimal("1159.25"), totals.due());
        Totals paid = Totals.of(Country.FRANCE.sampleLines(), List.of(), true);
        assertEquals(new BigDecimal("1211.35"), paid.paid());
        assertEquals(new BigDecimal("0.00"), paid.due());
    }

    /** Letters outside Latin-1 and the characters XML reserves reach the XML and the drawn page unchanged. */
    @Test
    void textSurvivesIntoXmlAndPage() throws Exception {
        String description = "A & B <C> \"ł\" ß";
        TestInvoice invoice = new TestInvoice(Country.GERMANY, Format.ZUGFERD_EN16931, Process.BILLING, false, "T-1",
            DAY, "", null, List.of(line(description, "1.125", "12.3456", "19")), List.of());
        Path pdf = folder.resolve("text.pdf");
        Files.write(pdf, SERVICE.convertToFacturx(SERVICE.createTestInvoice(invoice), folder));

        assertEquals(description, XmlSupport.text(XmlSupport.parse(SERVICE.extractPrimaryXml(pdf)),
            "//*[local-name()='SpecifiedTradeProduct']/*[local-name()='Name']"));
        try (var document = Loader.loadPDF(pdf.toFile())) {
            String page = new PDFTextStripper().getText(document);
            assertTrue(page.contains("ł"), page);
            assertTrue(page.contains("Musterstraße 10"), page);
        }
    }

    /** Each country has its own companies: local addresses, numbers of that country, correct check digits. */
    @Test
    void companiesBelongToTheirCountry() {
        Set<String> seen = new HashSet<>();
        for (Country country : Country.values()) {
            for (Company company : List.of(country.seller(), country.buyer())) {
                assertTrue(company.vatId().startsWith(country.code()), company.vatId());
                assertTrue(seen.add(company.vatId()) && seen.add(company.street() + company.city())
                    && seen.add(company.name()), company.toString());
                assertTrue(hasValidCheckDigits(country, company.vatId().replaceAll("[^0-9]", "")), company.vatId());
                assertTrue(company.postalCode().matches(switch (country) {
                    case AUSTRIA, BELGIUM -> "[0-9]{4}";
                    case FRANCE, GERMANY, ITALY, SPAIN -> "[0-9]{5}";
                    case POLAND -> "[0-9]{2}-[0-9]{3}";
                    case UNITED_KINGDOM -> "[A-Z]{1,2}[0-9][A-Z0-9]? [0-9][A-Z]{2}";
                }), company.postalCode());
            }
        }
        assertEquals("10 Example Street, London EC1A 1BB",
            Country.UNITED_KINGDOM.seller().address(Country.UNITED_KINGDOM));
        assertEquals("Via dell'Esempio 10, 00184 Roma RM", Country.ITALY.seller().address(Country.ITALY));
    }

    private static boolean hasValidCheckDigits(Country country, String digits) {
        return switch (country) {
            case FRANCE -> luhn(digits.substring(2)) && Integer.parseInt(digits.substring(0, 2))
                == (12 + 3 * (Integer.parseInt(digits.substring(2)) % 97)) % 97;
            case BELGIUM -> 97 - Integer.parseInt(digits.substring(0, 8)) % 97 == Integer.parseInt(digits.substring(8));
            case AUSTRIA -> {
                int sum = 4;
                for (int i = 0; i < 7; i++) {
                    int term = (digits.charAt(i) - '0') * (1 + i % 2);
                    sum += term / 10 + term % 10;
                }
                yield digits.length() == 8 && (sum + digits.charAt(7) - '0') % 10 == 0;
            }
            case ITALY, SPAIN -> luhn(digits);
            case POLAND -> weighted(digits, 6, 5, 7, 2, 3, 4, 5, 6, 7) % 11 == digits.charAt(9) - '0';
            case UNITED_KINGDOM ->
                (weighted(digits, 8, 7, 6, 5, 4, 3, 2) + Integer.parseInt(digits.substring(7))) % 97 == 0;
            case GERMANY -> {
                int product = 10;
                for (int i = 0; i < 8; i++) {
                    int sum = (digits.charAt(i) - '0' + product) % 10;
                    product = 2 * (sum == 0 ? 10 : sum) % 11;
                }
                yield (11 - product) % 10 == digits.charAt(8) - '0';
            }
        };
    }

    private static int weighted(String digits, int... weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (digits.charAt(i) - '0') * weights[i];
        }
        return sum;
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = (digits.charAt(digits.length() - 1 - i) - '0') * (i % 2 + 1);
            sum += digit / 10 + digit % 10;
        }
        return sum % 10 == 0;
    }

    @Test
    void refusesWhatNoInvoiceCanHold() {
        List<Line> sample = Country.FRANCE.sampleLines();
        assertRefused("Invoice number", () -> invoice("A B", sample, List.of()));
        assertRefused("Description", () -> line(" ", "1", "1", "20"));
        assertRefused("Description", () -> line("a" + (char) 1, "1", "1", "20"));
        assertRefused("Description", () -> line("a" + (char) 0xD800, "1", "1", "20"));
        assertRefused("Quantity", () -> line("a", "0", "1", "20"));
        assertRefused("Quantity", () -> line("a", "1.0001", "1", "20"));
        assertRefused("Net price", () -> line("a", "1", "100000", "20"));
        assertRefused("Discount or charge", () -> discount(0, "0.001"));
        assertRefused("VAT rate", () -> invoice("A", List.of(line("a", "1", "1", "19")), List.of()));
        assertRefused("larger than its line", () -> invoice("A", sample, List.of(discount(1, "124.51"))));
        assertRefused("larger than the lines at 20 %",
            () -> invoice("A", sample, List.of(discount(Adjustment.WHOLE_INVOICE, "900.01"))));
        assertRefused("not available", () -> new TestInvoice(Country.SPAIN, Format.XRECHNUNG_UBL, Process.BILLING,
            false, "A", DAY, "", null, Country.SPAIN.sampleLines(), List.of()));
        assertRefused("not valid", () -> new TestInvoice(Country.FRANCE, Format.FACTURX_EN16931, Process.S2, true, "A",
            DAY, "B", DAY, sample, List.of()));
        assertFalse(TestInvoice.isValidDate(LocalDate.of(1999, 12, 31)));
    }

    private static void assertRefused(String message, Executable action) {
        String actual = assertThrows(FacturxException.class, action).getMessage();
        assertTrue(actual.contains(message), actual);
    }

    private static TestInvoice invoice(String number, List<Line> lines, List<Adjustment> adjustments) {
        return new TestInvoice(Country.FRANCE, Format.FACTURX_EN16931, Process.S1, false, number, DAY, "", null, lines,
            adjustments);
    }

    private static List<Adjustment> allAdjustments(Country country) {
        List<Line> lines = country.sampleLines();
        return List.of(discount(0, "10.01"),
            new Adjustment(true, 0, new BigDecimal("3.330"), null),
            new Adjustment(false, Adjustment.WHOLE_INVOICE, new BigDecimal("50.05"), lines.getFirst().vatRate()),
            new Adjustment(true, Adjustment.WHOLE_INVOICE, new BigDecimal("15.15"), lines.getLast().vatRate()));
    }

    private static Adjustment discount(int line, String amount) {
        return new Adjustment(false, line, new BigDecimal(amount), new BigDecimal("20"));
    }

    private static Line line(String description, String quantity, String price, String rate) {
        return new Line(description, new BigDecimal(quantity), new BigDecimal(price), new BigDecimal(rate));
    }
}

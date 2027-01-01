package com.facturxutils.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What a test invoice is made from: a country with its two fictional companies, a format, a process (BT-23),
 * a few lines and optional discounts and charges. {@link FacturxService#createTestInvoice} writes it as UBL,
 * ebInterface, FatturaPA or KSeF FA(3).
 *
 * <p>The companies do not exist. Their identifiers have correct check digits, so other software accepts them,
 * and were not found in the public registers that could be asked (VIES, the French and Polish company
 * registers, Companies House).
 */
public record TestInvoice(
    Country country,
    Format format,
    Process process,
    boolean creditNote,
    String number,
    LocalDate issueDate,
    String precedingNumber,
    LocalDate precedingDate,
    List<Line> lines,
    List<Adjustment> adjustments
) {
    public static final int MAX_LINES = 5;
    public static final int MAX_ADJUSTMENTS = 5;
    public static final BigDecimal MAX_QUANTITY = new BigDecimal("9999");
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("99999.99");
    private static final int MAX_DESCRIPTION = 100;
    private static final int MAX_FATTURAPA_NUMBER = 20;
    /** The characters and length the French rules allow in an invoice number (BR-FR-01, BR-FR-02). */
    private static final Pattern NUMBER = Pattern.compile("[A-Za-z0-9\\-+_/]{1,35}");

    public TestInvoice {
        Objects.requireNonNull(country, "country");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(process, "process");
        lines = List.copyOf(lines);
        adjustments = List.copyOf(adjustments);
        if (!country.formats().contains(format)) {
            throw new FacturxException(FacturxException.Code.TEST_FORMAT, format.label() + " is not available for " + country.label() + ".");
        }
        if (!processes(country, format, creditNote).contains(process)) {
            throw new FacturxException(FacturxException.Code.TEST_PROCESS, "The process " + process.value() + " is not valid for this document.");
        }
        requireNumber(format, "Invoice number", number);
        requireDate(format, "Issue date", issueDate);
        if (creditNote) {
            requireNumber(format, "Preceding invoice", precedingNumber);
            requireDate(format, "Preceding invoice date", precedingDate);
        } else {
            precedingNumber = "";
            precedingDate = null;
        }
        if (lines.isEmpty() || lines.size() > MAX_LINES || adjustments.size() > MAX_ADJUSTMENTS) {
            throw new FacturxException(FacturxException.Code.TEST_LINES, "A test invoice has 1 to " + MAX_LINES + " lines and at most "
                + MAX_ADJUSTMENTS + " discounts and charges.");
        }
        for (Line line : lines) {
            requireRate(country, line.vatRate());
            if (format == Format.FATTURAPA && line.description().chars().anyMatch(c -> c > 0xFF)) {
                throw new FacturxException(FacturxException.Code.TEST_LATIN_DESCRIPTION,
                    "Description: FatturaPA takes the letters of Western Europe only, and no € sign");
            }
        }
        for (Adjustment adjustment : adjustments) {
            if (adjustment.line() >= lines.size()) {
                throw new FacturxException(FacturxException.Code.TEST_ADJUSTMENT, "A discount or charge belongs to a line that does not exist.");
            }
            if (adjustment.line() < 0) {
                requireRate(country, adjustment.vatRate());
            }
        }
        Totals totals = Totals.of(lines, adjustments, process.alreadyPaid());
        if (totals.lineAmounts().stream().anyMatch(amount -> amount.signum() < 0)) {
            throw new FacturxException(FacturxException.Code.TEST_DISCOUNT, "A discount is larger than its line");
        }
        for (VatTotal vat : totals.vat()) {
            if (vat.taxable().signum() < 0) {
                throw new FacturxException(FacturxException.Code.TEST_DISCOUNT, "The discount is larger than the lines at " + vat.rate().toPlainString()
                    + " % VAT");
            }
        }
    }

    /** The totals as the invoice states them. */
    public Totals totals() {
        return Totals.of(lines, adjustments, process.alreadyPaid());
    }

    /** The processes (BT-23) the rules of {@code format} accept; the first is the usual one. */
    public static List<Process> processes(Country country, Format format, boolean creditNote) {
        return switch (format) {
            case PEPPOL_BIS, PEPPOL_SELF_BILLING -> {
                List<Process> processes = new ArrayList<>(List.of(
                    format == Format.PEPPOL_BIS ? Process.BILLING : Process.SELF_BILLING,
                    Process.BILLING_WITH_RESPONSE));
                if (country == Country.FRANCE) {
                    processes.addAll(List.of(Process.FRANCE_REGULATED, Process.FRANCE_NON_REGULATED));
                }
                yield List.copyOf(processes);
            }
            case FACTURX_EN16931, FACTURX_EXTENDED, EXTENDED_CTC_FR -> creditNote
                // The French rules ask an already paid document for a due date, which a credit note does not have.
                ? List.of(Process.S1, Process.B1, Process.M1)
                : List.of(Process.S1, Process.B1, Process.M1, Process.S2, Process.B2, Process.M2);
            case XRECHNUNG_UBL, XRECHNUNG_CII, ZUGFERD_EN16931, ZUGFERD_XRECHNUNG -> List.of(Process.BILLING);
            case EBINTERFACE, FATTURAPA, KSEF -> List.of(Process.NONE);
        };
    }

    public static boolean isValidNumber(String number) {
        return number != null && NUMBER.matcher(number).matches();
    }

    public static boolean isValidDate(LocalDate date) {
        return date != null && date.getYear() >= 2000 && date.getYear() <= 2099;
    }

    /** FatturaPA allows 20 characters, of which the SdI wants one to be a digit (00425). */
    public static boolean isValidNumber(Format format, String number) {
        return isValidNumber(number) && (format != Format.FATTURAPA
            || number.length() <= MAX_FATTURAPA_NUMBER && number.chars().anyMatch(c -> c >= '0' && c <= '9'));
    }

    /** The schema of KSeF takes due dates from July 2016 to the first day of 2050. */
    public static boolean isValidDate(Format format, LocalDate date) {
        return isValidDate(date) && (format != Format.KSEF || date.getYear() >= 2017 && date.getYear() < 2049);
    }

    private static void requireNumber(Format format, String field, String value) {
        if (!isValidNumber(value)) {
            throw new FacturxException(FacturxException.Code.TEST_NUMBER, field + ": 1 to 35 letters, digits or - + _ /");
        }
        if (!isValidNumber(format, value)) {
            throw new FacturxException(FacturxException.Code.TEST_NUMBER,
                field + ": FatturaPA takes at most 20 characters, one of them a digit");
        }
    }

    private static void requireDate(Format format, String field, LocalDate date) {
        if (!isValidDate(format, date)) {
            throw new FacturxException(FacturxException.Code.TEST_DATE,
                field + (format == Format.KSEF ? ": a date from 2017 to 2048" : ": a date from 2000 to 2099"));
        }
    }

    private static void requireRate(Country country, BigDecimal rate) {
        if (country.vatRates().stream().noneMatch(known -> known.compareTo(rate) == 0)) {
            throw new FacturxException(FacturxException.Code.TEST_RATE, rate.toPlainString() + " % is not a VAT rate of " + country.label() + ".");
        }
    }

    private static BigDecimal requirePositive(BigDecimal value, int decimals, BigDecimal max, String message) {
        if (value == null || value.signum() <= 0 || value.compareTo(max) > 0
            || value.stripTrailingZeros().scale() > decimals) {
            throw new FacturxException(FacturxException.Code.TEST_AMOUNT, message);
        }
        return value;
    }

    /** One invoice line: quantity times net price, at one VAT rate. */
    public record Line(String description, BigDecimal quantity, BigDecimal netPrice, BigDecimal vatRate) {
        public Line {
            description = description == null ? "" : description.strip();
            if (description.isEmpty() || description.length() > MAX_DESCRIPTION || !isXmlText(description)) {
                throw new FacturxException(FacturxException.Code.TEST_DESCRIPTION, "Description: 1 to " + MAX_DESCRIPTION + " characters");
            }
            requirePositive(quantity, 3, MAX_QUANTITY, "Quantity: above 0, up to 9,999, at most 3 decimals");
            requirePositive(netPrice, 4, MAX_AMOUNT, "Net price: above 0, up to 99,999.99, at most 4 decimals");
            Objects.requireNonNull(vatRate, "vatRate");
        }

        /** Quantity times net price, before the line's own discounts and charges. */
        public BigDecimal amount() {
            return quantity.multiply(netPrice).setScale(2, RoundingMode.HALF_UP);
        }

        private static boolean isXmlText(String text) {
            return text.codePoints().allMatch(c -> c == '\t' || c >= 0x20 && c <= 0xD7FF || c >= 0xE000 && c <= 0xFFFD
                || c >= 0x10000);
        }
    }

    /**
     * A discount or a freight charge, as an amount without VAT, on line {@code line} (from 0) or, with
     * {@link #WHOLE_INVOICE}, on the whole invoice. {@code vatRate} counts only there: on a line, the line's does.
     */
    public record Adjustment(boolean charge, int line, BigDecimal amount, BigDecimal vatRate) {
        public static final int WHOLE_INVOICE = -1;

        public Adjustment {
            requirePositive(amount, 2, MAX_AMOUNT, "Discount or charge: above 0, up to 99,999.99, at most 2 decimals");
            amount = amount.setScale(2);
            if (line < WHOLE_INVOICE) {
                throw new IllegalArgumentException("line");
            }
            if (line == WHOLE_INVOICE) {
                Objects.requireNonNull(vatRate, "vatRate");
            }
        }

        BigDecimal signed() {
            return charge ? amount : amount.negate();
        }
    }

    /** The taxable amount and VAT of one rate. */
    public record VatTotal(BigDecimal rate, BigDecimal taxable, BigDecimal tax) {
    }

    /**
     * The totals of EN 16931: each amount rounded to the cent where it is first stated, VAT per rate on the sum of
     * its lines, discounts and charges. {@code vat} starts with the highest rate.
     */
    public record Totals(List<BigDecimal> lineAmounts, BigDecimal lines, BigDecimal discounts, BigDecimal charges,
                         BigDecimal net, List<VatTotal> vat, BigDecimal tax, BigDecimal total, BigDecimal paid,
                         BigDecimal due) {
        public Totals {
            lineAmounts = List.copyOf(lineAmounts);
            vat = List.copyOf(vat);
        }

        /** Also for input no invoice could have, such as a discount above its line: the form shows what it adds up to. */
        public static Totals of(List<Line> lines, List<Adjustment> adjustments, boolean alreadyPaid) {
            BigDecimal zero = BigDecimal.ZERO.setScale(2);
            List<BigDecimal> lineAmounts = new ArrayList<>();
            Map<BigDecimal, BigDecimal> taxable = new TreeMap<>(Comparator.<BigDecimal>naturalOrder().reversed());
            BigDecimal sum = zero;
            for (int index = 0; index < lines.size(); index++) {
                BigDecimal amount = lines.get(index).amount();
                for (Adjustment adjustment : adjustments) {
                    if (adjustment.line() == index) {
                        amount = amount.add(adjustment.signed());
                    }
                }
                lineAmounts.add(amount);
                sum = sum.add(amount);
                taxable.merge(lines.get(index).vatRate(), amount, BigDecimal::add);
            }
            BigDecimal discounts = zero;
            BigDecimal charges = zero;
            for (Adjustment adjustment : adjustments) {
                if (adjustment.line() == Adjustment.WHOLE_INVOICE) {
                    taxable.merge(adjustment.vatRate(), adjustment.signed(), BigDecimal::add);
                    if (adjustment.charge()) {
                        charges = charges.add(adjustment.amount());
                    } else {
                        discounts = discounts.add(adjustment.amount());
                    }
                }
            }
            List<VatTotal> vat = new ArrayList<>();
            BigDecimal tax = zero;
            for (Map.Entry<BigDecimal, BigDecimal> rate : taxable.entrySet()) {
                BigDecimal amount = rate.getValue().multiply(rate.getKey()).movePointLeft(2)
                    .setScale(2, RoundingMode.HALF_UP);
                vat.add(new VatTotal(rate.getKey(), rate.getValue(), amount));
                tax = tax.add(amount);
            }
            BigDecimal net = sum.subtract(discounts).add(charges);
            BigDecimal total = net.add(tax);
            BigDecimal paid = alreadyPaid ? total : zero;
            return new Totals(lineAmounts, sum, discounts, charges, net, vat, tax, total, paid, total.subtract(paid));
        }
    }

    /** How the finished test invoice is stored. */
    public enum Container {
        UBL(".xml"),
        CII(".xml"),
        EBINTERFACE(".xml"),
        FATTURAPA(".xml"),
        KSEF(".xml"),
        /** A PDF that carries the CII XML. */
        PDF(".pdf");

        private final String extension;

        Container(String extension) {
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }
    }

    /** A document format: its specification identifier (BT-24), container, type codes (BT-3) and rule set. */
    public enum Format {
        PEPPOL_BIS("Peppol BIS Billing 3.0 (UBL XML)", Container.UBL,
            "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0", "380", "381",
            ValidationProfile.DEFAULT),
        PEPPOL_SELF_BILLING("Peppol BIS Self-Billing 3.0 (UBL XML)", Container.UBL,
            "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:selfbilling:3.0", "389", "261",
            ValidationProfile.DEFAULT),
        FACTURX_EN16931("Factur-X EN 16931 (PDF)", Container.PDF, "urn:cen.eu:en16931:2017", "380", "381",
            ValidationProfile.FRANCE_CTC),
        FACTURX_EXTENDED("Factur-X EXTENDED (PDF)", Container.PDF,
            "urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:extended", "380", "381",
            ValidationProfile.FRANCE_CTC),
        EXTENDED_CTC_FR("France CTC EXTENDED-CTC-FR (CII XML)", Container.CII,
            "urn:cen.eu:en16931:2017#conformant#urn.cpro.gouv.fr:1p0:extended-ctc-fr", "380", "381",
            ValidationProfile.FRANCE_CTC),
        XRECHNUNG_UBL("XRechnung 3.0 (UBL XML)", Container.UBL,
            "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0", "380", "381",
            ValidationProfile.DEFAULT),
        XRECHNUNG_CII("XRechnung 3.0 (CII XML)", Container.CII,
            "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0", "380", "381",
            ValidationProfile.DEFAULT),
        ZUGFERD_EN16931("ZUGFeRD EN 16931 (PDF)", Container.PDF, "urn:cen.eu:en16931:2017", "380", "381",
            ValidationProfile.DEFAULT),
        /** The ZUGFeRD reference profile XRECHNUNG: XRechnung 3.0 CII in a PDF, as xrechnung.xml. */
        ZUGFERD_XRECHNUNG("ZUGFeRD XRECHNUNG (PDF)", Container.PDF,
            "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0", "380", "381",
            ValidationProfile.DEFAULT),
        /** The Austrian format. Its type codes are words and its specification is the namespace of the version. */
        EBINTERFACE("ebInterface 6.1 (XML)", Container.EBINTERFACE, "http://www.ebinterface.at/schema/6p1/",
            "Invoice", "CreditMemo", ValidationProfile.DEFAULT),
        /** The Italian format. Its specification is the namespace, as for the other two formats that are not EN 16931. */
        FATTURAPA("FatturaPA 1.2 (XML)", Container.FATTURAPA,
            "http://ivaservizi.agenziaentrate.gov.it/docs/xsd/fatture/v1.2", "TD01", "TD04", ValidationProfile.DEFAULT),
        /** The Polish format, which corrects an invoice (KOR) instead of crediting it. */
        KSEF("KSeF FA(3) (XML)", Container.KSEF, "http://crd.gov.pl/wzor/2025/06/25/13775/", "VAT", "KOR",
            ValidationProfile.DEFAULT);

        private final String label;
        private final Container container;
        private final String specification;
        private final String invoiceType;
        private final String creditNoteType;
        private final ValidationProfile validationProfile;

        Format(String label, Container container, String specification, String invoiceType, String creditNoteType,
               ValidationProfile validationProfile) {
            this.label = label;
            this.container = container;
            this.specification = specification;
            this.invoiceType = invoiceType;
            this.creditNoteType = creditNoteType;
            this.validationProfile = validationProfile;
        }

        public String label() {
            return label;
        }

        public Container container() {
            return container;
        }

        public String specification() {
            return specification;
        }

        public String typeCode(boolean creditNote) {
            return creditNote ? creditNoteType : invoiceType;
        }

        /** The rules the document is made for: France CTC for the French formats, else those it names itself. */
        public ValidationProfile validationProfile() {
            return validationProfile;
        }
    }

    /** A business process (BT-23). */
    public enum Process {
        BILLING("urn:fdc:peppol.eu:2017:poacc:billing:01:1.0", "Billing"),
        SELF_BILLING("urn:fdc:peppol.eu:2017:poacc:selfbilling:01:1.0", "Self-billing"),
        BILLING_WITH_RESPONSE("urn:peppol:bis:billing_with_response", "Billing with response"),
        FRANCE_REGULATED("urn:peppol:france:billing:regulated", "France, regulated"),
        FRANCE_NON_REGULATED("urn:peppol:france:billing:non-regulated", "France, non-regulated"),
        S1("S1", "Services"),
        B1("B1", "Goods"),
        M1("M1", "Goods and services"),
        S2("S2", "Services, already paid"),
        B2("B2", "Goods, already paid"),
        M2("M2", "Goods and services, already paid"),
        /** ebInterface, FatturaPA and KSeF state no process. */
        NONE("", "None");

        private final String value;
        private final String label;

        Process(String value, String label) {
            this.value = value;
            this.label = label;
        }

        public String value() {
            return value;
        }

        public String label() {
            return label;
        }

        /** The French rules then want the paid amount to be the total and nothing due (BR-FR-CO-09). */
        public boolean alreadyPaid() {
            return this == S2 || this == B2 || this == M2;
        }
    }

    /**
     * A fictional company. {@code region}, {@code legalId} and {@code legalIdScheme} may be empty.
     */
    public record Company(String name, String street, String postalCode, String city, String region, String vatId,
                          String legalId, String legalIdScheme, String endpointScheme, String endpointId) {
        /** The address as the country writes it on one line. */
        public String address(Country country) {
            String town = country == Country.UNITED_KINGDOM ? city + " " + postalCode : postalCode + " " + city;
            return street + ", " + town + (region.isEmpty() ? "" : " " + region);
        }

        public String participantId() {
            return endpointScheme + ":" + endpointId;
        }
    }

    /** A country: its currency, VAT rates with the standard one first, formats with the usual one first, and companies. */
    public enum Country {
        // Fictional UIDs. VIES returned valid=false for both. The optional legal ID is omitted.
        AUSTRIA("AT", "Austria", "EUR", "20 13 10 4.9 0", "10", "",
            List.of(Format.EBINTERFACE, Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Musterlieferant Test GmbH", "Beispielgasse 10", "1040", "Wien", "", "ATU99999993",
                "", "", "9914", "ATU99999993"),
            new Company("Mustereinkauf Test GmbH", "Musterweg 25", "8010", "Graz", "", "ATU99999984",
                "", "", "9914", "ATU99999984")),
        BELGIUM("BE", "Belgium", "EUR", "21 12 6 0", "6", "",
            List.of(Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller BV", "Voorbeeldstraat 10", "1000", "Brussel", "", "BE0999999922",
                "0999999922", "0208", "0208", "0999999922"),
            new Company("Test Buyer SRL", "Rue de l'Exemple 25", "4000", "Liège", "", "BE0999999823",
                "0999999823", "0208", "0208", "0999999823")),
        FRANCE("FR", "France", "EUR", "20 10 5.5 0", "5.5", "",
            List.of(Format.FACTURX_EN16931, Format.FACTURX_EXTENDED, Format.EXTENDED_CTC_FR, Format.PEPPOL_BIS,
                Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller SARL", "10 rue de l'Exemple", "75002", "Paris", "", "FR79999999956",
                "999999956", "0002", "0225", "999999956"),
            new Company("Test Buyer SAS", "25 avenue du Modèle", "69003", "Lyon", "", "FR54999999980",
                "999999980", "0002", "0225", "999999980")),
        GERMANY("DE", "Germany", "EUR", "19 7 0", "7", "",
            List.of(Format.XRECHNUNG_UBL, Format.XRECHNUNG_CII, Format.ZUGFERD_EN16931, Format.ZUGFERD_XRECHNUNG,
                Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller GmbH", "Musterstraße 10", "10115", "Berlin", "", "DE999999995",
                "HRB 999998", "", "9930", "DE999999995"),
            new Company("Test Buyer GmbH", "Beispielweg 25", "80331", "München", "", "DE999999987",
                "HRB 999999", "", "9930", "DE999999987")),
        ITALY("IT", "Italy", "EUR", "22 10 5 4 0", "4", "",
            List.of(Format.FATTURAPA, Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller S.r.l.", "Via dell'Esempio 10", "00184", "Roma", "RM", "IT99999990585",
                "99999990585", "", "0211", "IT99999990585"),
            new Company("Test Buyer S.r.l.", "Via del Modello 25", "20121", "Milano", "MI", "IT99999980156",
                "99999980156", "", "0211", "IT99999980156")),
        POLAND("PL", "Poland", "PLN", "23 8 5 0", "5", "",
            List.of(Format.KSEF, Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller Sp. z o.o.", "ul. Przykładowa 10", "00-001", "Warszawa", "", "PL9999999982",
                "9999999982", "", "9945", "PL9999999982"),
            new Company("Test Buyer Sp. z o.o.", "ul. Wzorcowa 25", "30-001", "Kraków", "", "PL9999999976",
                "9999999976", "", "9945", "PL9999999976")),
        SPAIN("ES", "Spain", "EUR", "21 10 4 0", "4",
            "A Peppol invoice. The format of the Spanish tax agency (AEAT) for domestic invoices is not available here.",
            List.of(Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller S.L.", "Calle del Ejemplo 10", "28001", "Madrid", "", "ESB28999993",
                "B28999993", "", "9920", "ESB28999993"),
            new Company("Test Buyer S.L.", "Avenida del Modelo 25", "46001", "València", "", "ESB46999991",
                "B46999991", "", "9920", "ESB46999991")),
        UNITED_KINGDOM("GB", "United Kingdom", "GBP", "20 5 0", "0", "",
            List.of(Format.PEPPOL_BIS, Format.PEPPOL_SELF_BILLING),
            new Company("Test Seller Ltd", "10 Example Street", "EC1A 1BB", "London", "", "GB999999973",
                "99999998", "", "9932", "GB999999973"),
            new Company("Test Buyer Ltd", "25 Sample Road", "M1 1AE", "Manchester", "", "GB999999875",
                "99999999", "", "9932", "GB999999875"));

        private final String code;
        private final String label;
        private final String currency;
        private final List<BigDecimal> vatRates;
        private final BigDecimal lowerRate;
        private final String note;
        private final List<Format> formats;
        private final Company seller;
        private final Company buyer;

        Country(String code, String label, String currency, String vatRates, String lowerRate, String note,
                List<Format> formats, Company seller, Company buyer) {
            this.code = code;
            this.label = label;
            this.currency = currency;
            this.vatRates = Pattern.compile(" ").splitAsStream(vatRates).map(BigDecimal::new).toList();
            this.lowerRate = new BigDecimal(lowerRate);
            this.note = note;
            this.formats = formats;
            this.seller = seller;
            this.buyer = buyer;
        }

        public String code() {
            return code;
        }

        public String label() {
            return label;
        }

        public String currency() {
            return currency;
        }

        public List<BigDecimal> vatRates() {
            return vatRates;
        }

        /** Which domestic format is missing here; empty when none is. */
        public String note() {
            return note;
        }

        public List<Format> formats() {
            return formats;
        }

        public Company seller() {
            return seller;
        }

        public Company buyer() {
            return buyer;
        }

        /** The two lines every new test invoice starts with; fixed, so amounts can be compared between tests. */
        public List<Line> sampleLines() {
            return List.of(
                new Line("Consulting day", new BigDecimal("2"), new BigDecimal("450.00"), vatRates.getFirst()),
                new Line("Training manual", new BigDecimal("5"), new BigDecimal("24.90"), lowerRate));
        }
    }
}

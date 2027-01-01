package com.facturxutils.core;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.w3c.dom.Element;

/**
 * FatturaPA, the Italian XML invoice format, and the checks of the Sistema di Interscambio (SdI), through which
 * every domestic invoice goes.
 *
 * <p>The checks follow "Elenco dei controlli effettuati sul file fattura", version 2.1, and the technical
 * specifications, version 1.10 (both read on 2027-01-01, in force from 2027-01-11), and keep their error codes.
 * They are errors: the SdI refuses such a file, and the invoice then counts as not issued. Left out are the checks
 * that need a register (tax numbers, recipient codes, duplicates) and those of the file name and its signature.
 */
final class FatturaPaSupport extends NationalFormat {
    static final String SYNTAX = "fatturapa";
    static final String NAMESPACE = "http://ivaservizi.agenziaentrate.gov.it/docs/xsd/fatture/v1.2";

    private static final Pattern OLD_NAMESPACE = Pattern.compile("http://www\\.fatturapa\\.gov\\.it/sdi/fatturapa/v(1\\.[01])");
    private static final String GROUP = "it.fatturapa";
    private static final BigDecimal HUNDRED = new BigDecimal(100);
    private static final BigDecimal CENT = new BigDecimal("0.01");
    private static final Set<String> SELF_INVOICES = Set.of("TD16", "TD17", "TD18", "TD19", "TD20", "TD29");
    private static final Set<String> BUYER_NEEDS_VAT_NUMBER =
        Set.of("TD16", "TD17", "TD18", "TD19", "TD20", "TD22", "TD23", "TD28", "TD29");
    private static final Set<String> FOREIGN_SELLER = Set.of("TD17", "TD18", "TD19", "TD28");
    private static final Set<String> RETIRED_NATURES = Set.of("N2", "N3", "N6");
    private static final Pattern SDI_MAILBOX = Pattern.compile("(?i)sdi[0-9]+@pec\\.fatturapa\\.it");
    private static final Pattern ITALIAN_NUMBER = Pattern.compile("[0-9]{11}");

    @Override
    boolean matches(Element root) {
        String namespace = Objects.toString(root.getNamespaceURI(), "");
        return "FatturaElettronica".equals(root.getLocalName())
            && (NAMESPACE.equals(namespace) || OLD_NAMESPACE.matcher(namespace).matches())
            || "FatturaElettronicaSemplificata".equals(root.getLocalName());
    }

    @Override
    String syntax() {
        return SYNTAX;
    }

    @Override
    ValidationLayer layer() {
        return ValidationLayer.IT_SDI;
    }

    @Override
    String profileName(Element root) {
        if ("FatturaElettronicaSemplificata".equals(root.getLocalName())) {
            return "FatturaPA simplified invoice";
        }
        var old = OLD_NAMESPACE.matcher(Objects.toString(root.getNamespaceURI(), ""));
        return "FatturaPA " + (old.matches() ? old.group(1) : "1.2");
    }

    @Override
    String vesId(Element root) {
        return NAMESPACE.equals(root.getNamespaceURI()) && "FatturaElettronica".equals(root.getLocalName())
            ? FacturxValidationRegistrySupport.latestVesId(GROUP, "invoice") : "";
    }

    /** The namespace stays the same from schema 1.2 to 1.2.4, and the file does not say which one it follows. */
    @Override
    boolean hasSchemaReleases() {
        return true;
    }

    @Override
    Finding unsupported(String profileName) {
        return new Finding("FATTURAPA-VERSION",
            profileName + " is not supported. Fakt-utils checks the ordinary FatturaPA invoice, format 1.2.");
    }

    @Override
    Finding scope(String profileName) {
        return new Finding("FATTURAPA-SCOPE", "Checked: the " + profileName + " schema and the checks of the Sistema di"
            + " Interscambio (SdI) that need no register. Tax numbers, recipient codes and duplicates were not looked up.");
    }

    /** A file may hold several invoices of one seller to one buyer. This is the first one. */
    @Override
    InvoiceSummary summarize(Element root, FacturxService.DocumentIdentity identity) {
        Element header = child(root, "FatturaElettronicaHeader");
        Element body = child(root, "FatturaElettronicaBody");
        Element general = child(body, "DatiGenerali", "DatiGeneraliDocumento");
        return new InvoiceSummary(
            text(general, "Numero"),
            text(general, "TipoDocumento"),
            text(general, "Data"),
            name(child(header, "CedentePrestatore")),
            name(child(header, "CessionarioCommittente")),
            text(general, "Divisa"),
            lines(body).size(),
            plain(sum(recaps(body).stream().map(recap -> text(recap, "Imposta")).toList())),
            text(general, "ImportoTotaleDocumento"),
            plain(sum(children(body, "DatiPagamento").stream()
                .flatMap(payment -> children(payment, "DettaglioPagamento").stream())
                .map(payment -> text(payment, "ImportoPagamento")).toList())),
            Objects.toString(root.getNamespaceURI(), ""),
            identity.syntaxId(),
            identity.profileName(),
            identity.vesId());
    }

    private static String name(Element party) {
        Element name = child(party, "DatiAnagrafici", "Anagrafica");
        String company = text(name, "Denominazione");
        return company.isEmpty() ? (text(name, "Nome") + " " + text(name, "Cognome")).strip() : company;
    }

    @Override
    List<NationalPage> pages(Element root, Locale language) {
        return FatturaPaPages.read(root, new NationalPageTexts(language, "it"), profileName(root));
    }

    @Override
    InvoicePartyDetails partyDetails(Element root, PeppolParty party) {
        Element element = child(root, "FatturaElettronicaHeader",
            party == PeppolParty.SELLER ? "CedentePrestatore" : "CessionarioCommittente");
        return new InvoicePartyDetails(party, vatNumber(element), text(element, "DatiAnagrafici", "CodiceFiscale"),
            text(element, "Sede", "Nazione"));
    }

    private static String vatNumber(Element party) {
        Element number = child(party, "DatiAnagrafici", "IdFiscaleIVA");
        return text(number, "IdPaese") + text(number, "IdCodice");
    }

    private static List<Element> lines(Element body) {
        return children(child(body, "DatiBeniServizi"), "DettaglioLinee");
    }

    private static List<Element> recaps(Element body) {
        return children(child(body, "DatiBeniServizi"), "DatiRiepilogo");
    }

    @Override
    void addRules(ValidationReport report, Element root, byte[] xml) {
        List<Element> bodies = children(root, "FatturaElettronicaBody");
        SdiRules rules = new SdiRules(report, root);
        rules.transmission();
        rules.taxNumbers();
        for (Element body : bodies) {
            rules.document(body);
            rules.parties(body);
            rules.lineValues(body);
            rules.recapitulation(body);
        }
        rules.lot(bodies);
    }

    private static final class SdiRules extends Rules {
        private final Element header;
        private final Element seller;
        private final Element buyer;

        SdiRules(ValidationReport report, Element root) {
            super(report, ValidationLayer.IT_SDI, root);
            header = child(root, "FatturaElettronicaHeader");
            seller = child(header, "CedentePrestatore");
            buyer = child(header, "CessionarioCommittente");
        }

        private void transmission() {
            Element transmission = child(header, "DatiTrasmissione");
            Element recipient = child(transmission, "CodiceDestinatario");
            String format = text(transmission, "FormatoTrasmissione");
            String code = text(transmission, "CodiceDestinatario");
            if (!format.equals(attribute(root, "versione"))) {
                error("SDI-00428", child(transmission, "FormatoTrasmissione"),
                    "FormatoTrasmissione and the attribute versione differ.");
            }
            boolean publicSector = "FPA12".equals(format);
            if (code.length() == (publicSector ? 7 : 6)) {
                error("SDI-00427", recipient, "CodiceDestinatario has 6 characters in an invoice to a public body"
                    + " (FPA12) and 7 in any other invoice (FPR12).");
            }
            if ("XXXXXXX".equals(code) && "IT".equals(country(buyer))) {
                error("SDI-00313", recipient, "The recipient code XXXXXXX is for buyers outside Italy.");
            }
            if (SDI_MAILBOX.matcher(text(transmission, "PECDestinatario")).matches()) {
                error("SDI-00330", child(transmission, "PECDestinatario"),
                    "PECDestinatario is a mailbox of the SdI, not of the buyer.");
            }
        }

        private static String country(Element party) {
            return text(party, "DatiAnagrafici", "IdFiscaleIVA", "IdPaese");
        }

        /**
         * The SdI looks the numbers up. A number with a wrong check digit is in no register, but the list of checks
         * does not say so, which makes this a warning.
         */
        private void taxNumbers() {
            vatNumber("SDI-00301", seller);
            vatNumber("SDI-00303", child(header, "RappresentanteFiscale"));
            vatNumber("SDI-00305", buyer);
        }

        private void vatNumber(String code, Element party) {
            Element number = child(party, "DatiAnagrafici", "IdFiscaleIVA", "IdCodice");
            if (number != null && "IT".equals(country(party)) && !hasCheckDigit(number.getTextContent().strip())) {
                warn(code, number, "The Italian VAT number has a wrong length or check digit. The SdI refuses numbers"
                    + " that are not registered.");
            }
        }

        private static boolean hasCheckDigit(String number) {
            if (!ITALIAN_NUMBER.matcher(number).matches()) {
                return false;
            }
            int sum = 0;
            for (int index = 0; index < number.length(); index++) {
                int digit = (number.charAt(index) - '0') * (1 + index % 2);
                sum += digit / 10 + digit % 10;
            }
            return sum % 10 == 0;
        }

        private void document(Element body) {
            Element general = child(body, "DatiGenerali", "DatiGeneraliDocumento");
            Element date = child(general, "Data");
            if (inFuture(text(date))) {
                warn("SDI-00403", date, "The invoice date is in the future. The SdI refuses the file until that day.");
            }
            if (text(general, "Numero").chars().noneMatch(c -> c >= '0' && c <= '9')) {
                error("SDI-00425", child(general, "Numero"), "The invoice number has no digit.");
            }
            LocalDate day = day(text(date));
            if ("TD04".equals(text(general, "TipoDocumento")) && day != null) {
                for (Element related : children(child(body, "DatiGenerali"), "DatiFattureCollegate")) {
                    LocalDate original = day(text(related, "Data"));
                    if (original != null && day.isBefore(original)) {
                        error("SDI-00418", child(related, "Data"), "The credit note is older than the invoice it refers to.");
                    }
                }
            }
            adjustments("SDI-00437", general);
            boolean withholding = child(general, "DatiRitenuta") != null;
            for (Element fund : children(general, "DatiCassaPrevidenziale")) {
                rate(fund);
                nature("SDI-00413", "SDI-00414", fund, false);
                if (!withholding && "SI".equals(text(fund, "Ritenuta"))) {
                    error("SDI-00415", fund, "The welfare fund contribution is subject to withholding tax, but DatiRitenuta"
                        + " is missing.");
                }
            }
            if (!withholding) {
                lines(body).stream().filter(line -> "SI".equals(text(line, "Ritenuta"))).findFirst().ifPresent(line ->
                    error("SDI-00411", line, "A line is subject to withholding tax, but DatiRitenuta is missing."));
            }
        }

        private void parties(Element body) {
            Element type = child(body, "DatiGenerali", "DatiGeneraliDocumento", "TipoDocumento");
            String code = text(type);
            String sellerNumber = FatturaPaSupport.vatNumber(seller);
            String buyerNumber = FatturaPaSupport.vatNumber(buyer);
            if (buyerNumber.isEmpty() && text(buyer, "DatiAnagrafici", "CodiceFiscale").isEmpty()) {
                error("SDI-00417", buyer, "The buyer needs a VAT number (IdFiscaleIVA) or a tax code (CodiceFiscale).");
            } else if (buyerNumber.isEmpty() && BUYER_NEEDS_VAT_NUMBER.contains(code)) {
                error("SDI-00475", buyer, "The document type " + code + " needs the VAT number of the buyer (IdFiscaleIVA).");
            }
            if (SELF_INVOICES.contains(code) && sellerNumber.equals(buyerNumber)) {
                error("SDI-00471", type, "With the document type " + code + " the seller and the buyer must differ.");
            }
            // With a tax code alone, the SdI looks up the VAT number that belongs to it.
            if ("TD21".equals(code) && !buyerNumber.isEmpty() && !sellerNumber.equals(buyerNumber)) {
                error("SDI-00472", type, "With the document type TD21 the seller and the buyer must be the same.");
            }
            boolean italian = "IT".equals(country(seller));
            if (italian && FOREIGN_SELLER.contains(code)) {
                error("SDI-00473", type, "The document type " + code + " needs a seller outside Italy.");
            } else if (!italian && "TD29".equals(code)) {
                error("SDI-00473", type, "The document type TD29 needs an Italian seller.");
            }
            if (!italian && !buyerNumber.isEmpty() && !"IT".equals(country(buyer))) {
                error("SDI-00476", type, "The seller or the buyer must be Italian.");
            }
        }

        private void lineValues(Element body) {
            String type = text(body, "DatiGenerali", "DatiGeneraliDocumento", "TipoDocumento");
            for (Element line : lines(body)) {
                rate(line);
                nature("SDI-00400", "SDI-00401", line, "TD16".equals(type));
                adjustments("SDI-00438", line);
                if ("TD21".equals(type) && number(line, "AliquotaIVA").signum() == 0) {
                    error("SDI-00474", line, "The document type TD21 allows no line with a VAT rate of zero.");
                }
                BigDecimal expected = lineTotal(line);
                if (expected.subtract(number(line, "PrezzoTotale")).abs().compareTo(CENT) > 0) {
                    error("SDI-00423", child(line, "PrezzoTotale"), "PrezzoTotale should be "
                        + shown(expected) + " (unit price with its discounts and surcharges, times quantity).");
                }
            }
        }

        /** Discounts and surcharges change the unit price one after the other; an amount goes before a percentage. */
        private static BigDecimal lineTotal(Element line) {
            BigDecimal price = number(line, "PrezzoUnitario");
            for (Element change : children(line, "ScontoMaggiorazione")) {
                BigDecimal amount = child(change, "Importo") != null ? number(change, "Importo")
                    : price.multiply(number(change, "Percentuale"), MathContext.DECIMAL128).divide(HUNDRED, MathContext.DECIMAL128);
                price = "SC".equals(text(change, "Tipo")) ? price.subtract(amount, MathContext.DECIMAL128)
                    : price.add(amount, MathContext.DECIMAL128);
            }
            return child(line, "Quantita") == null ? price : price.multiply(number(line, "Quantita"), MathContext.DECIMAL128);
        }

        /**
         * 00419 (fewer summaries than VAT rates) is left out: 00443 then reports the rate that is missing.
         */
        private void recapitulation(Element body) {
            boolean integration = "TD16".equals(text(body, "DatiGenerali", "DatiGeneraliDocumento", "TipoDocumento"));
            Map<BigDecimal, Element> recapOf = new TreeMap<>();
            Map<BigDecimal, BigDecimal> difference = new TreeMap<>();
            Set<String> natures = new HashSet<>();
            for (Element recap : recaps(body)) {
                rate(recap);
                nature("SDI-00429", "SDI-00430", recap, integration);
                natures.add(text(recap, "Natura"));
                if ("S".equals(text(recap, "EsigibilitaIVA")) && text(recap, "Natura").startsWith("N6")) {
                    error("SDI-00420", recap, "Split payment (EsigibilitaIVA S) cannot be combined with reverse charge (Natura N6).");
                }
                BigDecimal rate = number(recap, "AliquotaIVA");
                BigDecimal taxable = number(recap, "ImponibileImporto");
                BigDecimal tax = rate.multiply(taxable).divide(HUNDRED).setScale(2, RoundingMode.HALF_UP);
                if (tax.subtract(number(recap, "Imposta")).abs().compareTo(CENT) > 0) {
                    error("SDI-00421", child(recap, "Imposta"), "Imposta should be " + tax.toPlainString()
                        + " (VAT rate times ImponibileImporto).");
                }
                recapOf.putIfAbsent(rate, recap);
                difference.merge(rate, taxable.subtract(number(recap, "Arrotondamento")), BigDecimal::add);
            }
            List<Element> charged = new ArrayList<>(
                children(child(body, "DatiGenerali", "DatiGeneraliDocumento"), "DatiCassaPrevidenziale"));
            int funds = charged.size();
            charged.addAll(lines(body));
            Map<BigDecimal, Element> missingRates = new LinkedHashMap<>();
            Map<String, Element> missingNatures = new LinkedHashMap<>();
            for (int index = 0; index < charged.size(); index++) {
                Element element = charged.get(index);
                BigDecimal rate = number(element, "AliquotaIVA");
                if (recapOf.containsKey(rate)) {
                    difference.merge(rate, number(element, index < funds ? "ImportoContributoCassa" : "PrezzoTotale").negate(),
                        BigDecimal::add);
                } else {
                    missingRates.putIfAbsent(rate, element);
                }
                String nature = text(element, "Natura");
                if (!nature.isEmpty() && !natures.contains(nature)) {
                    missingNatures.putIfAbsent(nature, element);
                }
            }
            missingRates.forEach((rate, element) -> error("SDI-00443", child(element, "AliquotaIVA"),
                "No DatiRiepilogo has the VAT rate " + rate.toPlainString() + "."));
            missingNatures.forEach((nature, element) -> error("SDI-00444", child(element, "Natura"),
                "No DatiRiepilogo has the Natura " + nature + "."));
            difference.forEach((rate, amount) -> {
                if (amount.abs().compareTo(BigDecimal.ONE) > 0) {
                    error("SDI-00422", child(recapOf.get(rate), "ImponibileImporto"), "ImponibileImporto at the VAT rate "
                        + rate.toPlainString() + " differs by " + shown(amount.abs()) + " from the lines.");
                }
            });
        }

        private void rate(Element element) {
            BigDecimal rate = number(element, "AliquotaIVA");
            if (rate.signum() > 0 && rate.compareTo(BigDecimal.ONE) < 0) {
                error("SDI-00424", child(element, "AliquotaIVA"), "The VAT rate is not a percentage. Write 22.00, not 0.22.");
            }
        }

        /** Natura says why no VAT is charged. Only the integration of a reverse charge invoice, TD16, has both. */
        private void nature(String missing, String unexpected, Element element, boolean integration) {
            String nature = text(element, "Natura");
            boolean zero = number(element, "AliquotaIVA").signum() == 0;
            if (zero && nature.isEmpty()) {
                error(missing, element, "A VAT rate of zero needs Natura, the reason.");
            } else if (!zero && !nature.isEmpty() && !integration) {
                error(unexpected, child(element, "Natura"), "Natura is only for a VAT rate of zero.");
            }
            if (RETIRED_NATURES.contains(nature)) {
                error("SDI-00445", child(element, "Natura"), "Natura " + nature + " is no longer accepted. Use a detailed code, such as "
                    + nature + ".1.");
            }
        }

        private void adjustments(String code, Element parent) {
            for (Element change : children(parent, "ScontoMaggiorazione")) {
                if (child(change, "Percentuale") == null && child(change, "Importo") == null) {
                    error(code, change, "The discount or surcharge has neither Percentuale nor Importo.");
                }
            }
        }

        /** With Art73 the same number may return in the year, but not on the same day. */
        private void lot(List<Element> bodies) {
            if (bodies.size() < 2) {
                return;
            }
            info("SDI-LOT", root, "The file holds " + bodies.size() + " invoices. The Overview shows the first one.");
            Map<String, Integer> seen = new HashMap<>();
            for (Element body : bodies) {
                seen.merge(key(body, true), 1, Integer::sum);
                seen.merge(key(body, false), 1, Integer::sum);
            }
            for (Element body : bodies) {
                Element general = child(body, "DatiGenerali", "DatiGeneraliDocumento");
                if (seen.get(key(body, "SI".equals(text(general, "Art73")))) > 1) {
                    error("SDI-00409", child(general, "Numero"), "Two invoices of the file have the same number.");
                }
            }
        }

        private static String key(Element body, boolean wholeDate) {
            Element general = child(body, "DatiGenerali", "DatiGeneraliDocumento");
            String date = text(general, "Data");
            return (wholeDate ? date : date.substring(0, Math.min(4, date.length())))
                + ("TD04".equals(text(general, "TipoDocumento")) ? " credit " : " ") + text(general, "Numero");
        }

        /** The amount of a document that meets the schema; an optional one that is not there counts as zero. */
        private static BigDecimal number(Element parent, String name) {
            BigDecimal value = decimal(text(parent, name));
            return value == null ? BigDecimal.ZERO : value;
        }

        private static String shown(BigDecimal amount) {
            return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
    }
}

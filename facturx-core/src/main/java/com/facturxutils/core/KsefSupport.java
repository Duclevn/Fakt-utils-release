package com.facturxutils.core;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The structured invoice of KSeF, the Polish national e-invoicing system, in its logical structures FA(3) and FA(2),
 * and the checks KSeF makes when it takes a file.
 *
 * <p>The checks follow "Weryfikacja faktury" of the Ministry of Finance
 * (https://github.com/CIRFMF/ksef-docs/blob/main/faktury/weryfikacja-faktury.md, as of 2026-04-09). Left out are
 * duplicates, permissions and the transfer itself, which only KSeF can check.
 */
final class KsefSupport extends NationalFormat {
    static final String SYNTAX = "ksef";
    static final String FA3 = "http://crd.gov.pl/wzor/2025/06/25/13775/";

    private static final Map<String, String> VERSIONS = Map.of(FA3, "3.0.0", "http://crd.gov.pl/wzor/2023/06/29/12648/", "2.0.0");
    private static final String NAMESPACE_PREFIX = "http://crd.gov.pl/wzor/";
    private static final Pattern NIP = Pattern.compile("[0-9]{10}");
    private static final int[] NIP_WEIGHTS = {6, 5, 7, 2, 3, 4, 5, 6, 7};
    private static final int MAX_BYTES = 1_000_000;
    private static final int MAX_BYTES_WITH_ATTACHMENT = 3_000_000;
    private static final List<String> VAT_AMOUNTS = List.of("P_14_1", "P_14_2", "P_14_3", "P_14_4", "P_14_5");

    @Override
    boolean matches(Element root) {
        return "Faktura".equals(root.getLocalName())
            && Objects.toString(root.getNamespaceURI(), "").startsWith(NAMESPACE_PREFIX);
    }

    @Override
    String syntax() {
        return SYNTAX;
    }

    @Override
    ValidationLayer layer() {
        return ValidationLayer.PL_KSEF;
    }

    /** The header names the structure, as {@code FA (3)}. */
    @Override
    String profileName(Element root) {
        String form = attribute(child(root, "Naglowek", "KodFormularza"), "kodSystemowy").replace(" ", "");
        return form.isEmpty() ? "KSeF" : "KSeF " + form;
    }

    @Override
    String vesId(Element root) {
        String version = VERSIONS.get(root.getNamespaceURI());
        return version == null ? "" : "pl.ksef:ksef:" + version;
    }

    @Override
    Finding unsupported(String profileName) {
        return new Finding("KSEF-VERSION", profileName + " is not supported. Fakt-utils checks the structures FA(3) and FA(2).");
    }

    @Override
    Finding scope(String profileName) {
        return new Finding("KSEF-SCOPE", "Checked: the " + profileName + " schema and what KSeF checks in the file itself."
            + " The amounts were not recalculated.");
    }

    @Override
    InvoiceSummary summarize(Element root, FacturxService.DocumentIdentity identity) {
        Element invoice = child(root, "Fa");
        return new InvoiceSummary(
            text(invoice, "P_2"),
            text(invoice, "RodzajFaktury"),
            text(invoice, "P_1"),
            text(root, "Podmiot1", "DaneIdentyfikacyjne", "Nazwa"),
            text(root, "Podmiot2", "DaneIdentyfikacyjne", "Nazwa"),
            text(invoice, "KodWaluty"),
            children(invoice, "FaWiersz").size(),
            plain(sum(VAT_AMOUNTS.stream().map(name -> text(invoice, name)).toList())),
            text(invoice, "P_15"),
            plain(due(invoice)),
            Objects.toString(root.getNamespaceURI(), ""),
            identity.syntaxId(),
            identity.profileName(),
            identity.vesId());
    }

    /** What is to be paid before any payment: the amount of the settlement, or else the total. */
    private static BigDecimal payable(Element invoice) {
        if (child(invoice, "Rozliczenie", "DoRozliczenia") != null) {
            return BigDecimal.ZERO;
        }
        BigDecimal settled = decimal(text(invoice, "Rozliczenie", "DoZaplaty"));
        return settled == null ? decimal(text(invoice, "P_15")) : settled;
    }

    /** What the invoice says was paid already, or null. */
    static BigDecimal paid(Element invoice) {
        Element payment = child(invoice, "Platnosc");
        if ("1".equals(text(payment, "Zaplacono")) || "2".equals(text(payment, "ZnacznikZaplatyCzesciowej"))) {
            return payable(invoice);
        }
        return sum(children(payment, "ZaplataCzesciowa").stream().map(part -> text(part, "KwotaZaplatyCzesciowej")).toList());
    }

    /** What is left to be paid, or null when the invoice states no total. */
    static BigDecimal due(Element invoice) {
        BigDecimal payable = payable(invoice);
        BigDecimal paid = paid(invoice);
        BigDecimal due = payable == null || paid == null ? payable : payable.subtract(paid);
        return due != null && due.signum() == 0 ? BigDecimal.ZERO : due;
    }

    @Override
    List<NationalPage> pages(Element root, Locale language) {
        return new KsefPages(root, new NationalPageTexts(language, "pl")).read(profileName(root));
    }

    @Override
    InvoicePartyDetails partyDetails(Element root, PeppolParty party) {
        Element element = child(root, party == PeppolParty.SELLER ? "Podmiot1" : "Podmiot2");
        Element numbers = child(element, "DaneIdentyfikacyjne");
        String nip = text(numbers, "NIP");
        return new InvoicePartyDetails(party, nip.isEmpty() ? text(numbers, "KodUE") + text(numbers, "NrVatUE") : nip,
            text(numbers, "NrID"), text(element, "Adres", "KodKraju"));
    }

    @Override
    void addRules(ValidationReport report, Element root, byte[] xml) {
        KsefRules rules = new KsefRules(report, root);
        rules.file(xml);
        rules.content();
        rules.date();
        rules.taxNumbers();
    }

    private static final class KsefRules extends Rules {
        KsefRules(ValidationReport report, Element root) {
            super(report, ValidationLayer.PL_KSEF, root);
        }

        private void file(byte[] xml) {
            String encoding = root.getOwnerDocument().getXmlEncoding();
            boolean byteOrderMark = xml.length > 2 && (xml[0] & 0xFF) == 0xEF && (xml[1] & 0xFF) == 0xBB && (xml[2] & 0xFF) == 0xBF;
            if (byteOrderMark || encoding != null && !StandardCharsets.UTF_8.name().equalsIgnoreCase(encoding)) {
                error("KSEF-ENCODING", root, "KSeF takes UTF-8 without a byte order mark only.");
            }
            boolean attachment = child(root, "Zalacznik") != null;
            if (xml.length > (attachment ? MAX_BYTES_WITH_ATTACHMENT : MAX_BYTES)) {
                warn("KSEF-SIZE", root, "The file is larger than KSeF usually takes: 1 MB, or 3 MB with an attachment.");
            }
            if (!FA3.equals(root.getNamespaceURI())) {
                warn("KSEF-OLD-STRUCTURE", root, "KSeF takes new invoices in the structure FA(3) only, since 2026-02-01.");
            }
        }

        /** Looks for processing instructions and for the characters XML 1.0 discourages, each reported once. */
        private void content() {
            boolean instruction = false;
            boolean character = false;
            Node node = root.getOwnerDocument().getFirstChild();
            while (node != null && !(instruction && character)) {
                if (!instruction && node.getNodeType() == Node.PROCESSING_INSTRUCTION_NODE) {
                    instruction = true;
                    error("KSEF-INSTRUCTION", owner(node), "KSeF takes no XML processing instructions.");
                }
                if (!character && hasDiscouragedCharacter(node)) {
                    character = true;
                    error("KSEF-CHARACTER", owner(node), "The text holds a control character that KSeF does not take.");
                }
                node = next(node);
            }
        }

        private Element owner(Node node) {
            return node instanceof Element element ? element
                : node.getParentNode() instanceof Element parent ? parent : root;
        }

        private static Node next(Node node) {
            if (node.getFirstChild() != null) {
                return node.getFirstChild();
            }
            Node current = node;
            while (current != null && current.getNextSibling() == null) {
                current = current.getParentNode();
            }
            return current == null ? null : current.getNextSibling();
        }

        private static boolean hasDiscouragedCharacter(Node node) {
            if (node instanceof Element element) {
                for (int index = 0; index < element.getAttributes().getLength(); index++) {
                    if (isDiscouraged(((Attr) element.getAttributes().item(index)).getValue())) {
                        return true;
                    }
                }
                return false;
            }
            return node.getNodeValue() != null && isDiscouraged(node.getNodeValue());
        }

        private static boolean isDiscouraged(String text) {
            return text.codePoints().anyMatch(c -> c >= 0x7F && c <= 0x84 || c >= 0x86 && c <= 0x9F
                || c >= 0xFDD0 && c <= 0xFDEF || c > 0xFFFF && (c & 0xFFFE) == 0xFFFE);
        }

        private void date() {
            Element date = child(root, "Fa", "P_1");
            if (inFuture(text(date))) {
                warn("KSEF-DATE", date, "The invoice date is in the future. KSeF refuses the file until that day.");
            }
        }

        private void taxNumbers() {
            for (String party : List.of("Podmiot1", "Podmiot2", "Podmiot3", "PodmiotUpowazniony")) {
                for (Element element : children(root, party)) {
                    Element numbers = child(element, "DaneIdentyfikacyjne");
                    Element nip = child(numbers, "NIP");
                    if (nip != null && !hasCheckDigit(text(nip))) {
                        error("KSEF-NIP", nip, "The NIP has a wrong check digit.");
                    }
                    // The internal identifier of a unit: the NIP of its company, a hyphen and five digits.
                    Element unit = child(numbers, "IDWew");
                    if (unit != null && !hasCheckDigit(text(unit).split("-", 2)[0])) {
                        error("KSEF-NIP", unit, "The NIP in the internal identifier has a wrong check digit.");
                    }
                }
            }
        }

        private static boolean hasCheckDigit(String nip) {
            if (!NIP.matcher(nip).matches()) {
                return false;
            }
            int sum = 0;
            for (int index = 0; index < NIP_WEIGHTS.length; index++) {
                sum += (nip.charAt(index) - '0') * NIP_WEIGHTS[index];
            }
            return sum % 11 == nip.charAt(9) - '0';
        }
    }
}

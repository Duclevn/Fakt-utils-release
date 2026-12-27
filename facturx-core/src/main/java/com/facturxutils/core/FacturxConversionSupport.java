package com.facturxutils.core;

import com.facturxutils.core.internal.PintSpecification;
import com.facturxutils.core.internal.XmlSupport;
import com.helger.base.state.ESuccess;
import com.helger.cii.d16b.CIID16BCrossIndustryInvoiceTypeMarshaller;
import com.helger.diagnostics.error.list.ErrorList;
import com.helger.en16931.cii2ubl.en2017.CIID16BToUBL21Converter;
import com.helger.en16931.ubl2cii.UBLToCIIConversionHelper;
import com.helger.ubl21.UBL21Marshaller;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Serializable;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import un.unece.uncefact.data.standard.crossindustryinvoice._100.CrossIndustryInvoiceType;
import un.unece.uncefact.data.standard.unqualifieddatatype._100.AmountType;

final class FacturxConversionSupport {

    private static final String CAC_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String CBC_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    private static final String[][] FRANCE_CTC_SCHEMED_PARTY_ID_PATHS = {
        {"AccountingSupplierParty", "Party"},
        {"AccountingCustomerParty", "Party"},
        {"PayeeParty"},
        {"AccountingCustomerParty", "Party", "AgentParty"},
        {"PaymentMeans", "PaymentMandate", "PayerParty"},
        {"AccountingSupplierParty", "Party", "AgentParty"},
        {"AccountingCustomerParty", "Party", "ServiceProviderParty", "Party"},
        {"AccountingSupplierParty", "Party", "ServiceProviderParty", "Party"}
    };

    static Path convertUblToCii(Path sourceInvoice, byte[] ublXml) {
        UblToCiiResult result = convertUblToCiiContent(sourceInvoice, ublXml);
        Path output = result.suggestedOutputPath();
        try {
            AtomicFileSupport.writeNew(output, staged -> Files.write(staged, result.xml()));
            return output;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.SAVE_CII, "Could not save converted CII: " + e.getMessage(), e);
        }
    }

    static UblToCiiResult convertUblToCiiContent(Path sourceInvoice, byte[] ublXml) {
        FacturxService.requireXmlWithinLimit(ublXml);
        if (!FacturxXmlSupport.isUblSyntaxDocument(ublXml)) {
            throw new FacturxException(FacturxException.Code.NOT_UBL, "Cannot convert: XML is not UBL Invoice or CreditNote syntax.");
        }

        String specification = PintSpecification.of(XmlSupport.parse(ublXml));
        if (PintSpecification.isPint(specification)) {
            throw new FacturxException(FacturxException.Code.PINT_TO_CII, "Peppol PINT invoices exist in UBL only, so"
                + " this one was not converted to CII. It names " + specification + " (BT-24).");
        }

        Path source = sourceInvoice.toAbsolutePath();
        Path suggestedOutput = nextAvailablePath(ublToCiiOutputPath(source));
        try {
            ErrorList occurred = new ErrorList();
            CrossIndustryInvoiceType cii = UBLToCIIConversionHelper.convertUBL21AutoDetectToCIID16B(
                new ByteArrayInputStream(ublXml), occurred);
            if (cii == null || occurred.containsAtLeastOneError()) {
                String details = occurred.isEmpty() ? "" : " " + occurred;
                throw new FacturxException(FacturxException.Code.UBL_REJECTED, "The UBL-to-CII converter rejected this invoice." + details);
            }

            restoreZeroTaxTotal(ublXml, cii);
            byte[] convertedXml = new CIID16BCrossIndustryInvoiceTypeMarshaller()
                .setFormattedOutput(true)
                .getAsBytes(cii);
            if (convertedXml == null || convertedXml.length == 0) {
                throw new FacturxException(FacturxException.Code.CII_MISSING, "The UBL-to-CII converter did not produce a CII XML document.");
            }
            FacturxService.requireXmlWithinLimit(convertedXml);
            return new UblToCiiResult(convertedXml, suggestedOutput);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.TO_CII, "Could not convert UBL to CII: " + e.getMessage(), e);
        }
    }

    private static final String EN_16931 = "urn:cen.eu:en16931:2017";
    private static final String FACTURX_EXTENDED = EN_16931 + "#conformant#urn:factur-x.eu:1p0:extended";

    /** Factur-X and ZUGFeRD 2, also in the spellings of their first releases. */
    private static final Pattern FACTURX_PROFILE = Pattern.compile("(?:" + Pattern.quote(EN_16931)
        + "[#:](?:compliant|conformant)[#:])?(?:urn:)?(?:factur-x\\.eu:1p0|zugferd\\.de:2p\\d)"
        + ":(?:minimum|basicwl|basic|en16931|comfort|extended)");
    private static final Pattern XRECHNUNG = Pattern.compile(Pattern.quote(EN_16931)
        + "#compliant#urn:(?:xoev-de|xeinkauf\\.de):kosit:(?:standard:)?xrechnung_\\d+\\.\\d+");

    static String facturxSpecification(String specification) {
        String value = specification == null ? "" : specification.strip();
        String key = value.toLowerCase(Locale.ROOT);
        if (key.equals(EN_16931) || FACTURX_PROFILE.matcher(key).matches()) {
            return value;
        }
        if (key.startsWith(EN_16931 + "#") && key.contains("#conformant#")) {
            return FACTURX_EXTENDED;
        }
        if (key.startsWith(EN_16931 + "#compliant#")) {
            // XRechnung is a Factur-X profile of its own.
            return XRECHNUNG.matcher(key).matches() ? value : EN_16931;
        }
        throw new FacturxException(FacturxException.Code.FACTURX_PROFILE, value.isEmpty()
            ? "A Factur-X PDF needs an invoice that names its specification (BT-24)."
            : "A Factur-X PDF needs an invoice that follows EN 16931. This one names " + value + " (BT-24).");
    }

    /**
     * en16931-ubl2cii leaves this content out without a word, and the totals can still add up: groups of the UBL
     * extensions, and all but the last of several preceding invoices (BG-3).
     */
    private static void refuseLostUblContent(byte[] ubl) {
        Document document = XmlSupport.parse(ubl);
        for (String[] lost : new String[][] {{"SubInvoiceLine", "sub-lines"}, {"SubCreditNoteLine", "sub-lines"},
            {"BillingReferenceLine", "references to other lines"}, {"PrepaidPayment", "payment details"}}) {
            if (document.getElementsByTagNameNS(CAC_NS, lost[0]).getLength() > 0) {
                throw new FacturxException(FacturxException.Code.CONVERSION_LOSS, "This invoice has " + lost[1] + " (cac:" + lost[0]
                    + "), which the conversion to CII cannot keep. No Factur-X PDF was made.");
            }
        }
        NodeList earlier = document.getElementsByTagNameNS(CAC_NS, "BillingReference");
        Set<String> different = new HashSet<>();
        for (int index = 0, count = earlier.getLength(); index < count && different.size() < 2; index++) {
            if (earlier.item(index).getParentNode() != document.getDocumentElement()) {
                throw new FacturxException(FacturxException.Code.LINE_REFERENCE, "This invoice has a line that refers to an earlier invoice"
                    + " (cac:BillingReference), which the conversion to CII cannot keep. No Factur-X PDF was made.");
            }
            different.add(ConversionLoss.text((Element) earlier.item(index)));
        }
        if (different.size() > 1) {
            throw new FacturxException(FacturxException.Code.MULTIPLE_REFERENCES, "This invoice refers to several earlier invoices (cac:BillingReference), and the"
                + " conversion to CII keeps only one. No Factur-X PDF was made.");
        }
    }

    /** The specification identifier (BT-24) of XRechnung 3.0. */
    static final String XRECHNUNG_3_0 = EN_16931 + "#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";

    /**
     * The specification (BT-24) of a ZUGFeRD XRECHNUNG PDF made from an invoice with {@code specification}: an
     * XRechnung of any release, EN 16931 and its restrictions without extensions (Peppol BIS Billing, Factur-X
     * BASIC and EN 16931) become XRechnung 3.0, whose rules the CII then has to pass. XRechnung allows no extension, and MINIMUM and BASIC WL do not
     * hold a whole EN 16931 invoice.
     */
    static String xrechnungSpecification(String specification) {
        String value = specification == null ? "" : specification.strip();
        String key = value.toLowerCase(Locale.ROOT);
        boolean restriction = XRECHNUNG.matcher(key).matches()
            || key.equals(EN_16931)
            || key.startsWith(EN_16931 + "#compliant#") && !key.contains("#conformant#")
            || FACTURX_PROFILE.matcher(key).matches() && key.matches(".*:(?:basic|en16931|comfort)");
        if (restriction) {
            return XRECHNUNG_3_0;
        }
        throw new FacturxException(FacturxException.Code.XRECHNUNG_PROFILE, value.isEmpty()
            ? "A ZUGFeRD XRECHNUNG PDF needs an invoice that names its specification (BT-24)."
            : "XRechnung takes an invoice that follows EN 16931 without extensions. This one names " + value
                + " (BT-24). No ZUGFeRD XRECHNUNG PDF was made.");
    }

    /**
     * Why an invoice cannot become a ZUGFeRD XRECHNUNG PDF: the XRechnung rules it fails. Nothing is made up
     * for it, so the user adds what is missing.
     */
    static String xrechnungRefusal(List<ValidationIssue> failures) {
        StringBuilder message = new StringBuilder("This invoice does not meet XRechnung 3.0, so no ZUGFeRD XRECHNUNG"
            + " PDF was made. Nothing is filled in for it: add what is missing to the invoice and convert again.");
        int shown = 0;
        for (ValidationIssue failure : failures) {
            if (shown == 12) {
                message.append("\n- and ").append(failures.size() - shown).append(" more.");
                break;
            }
            message.append("\n- ").append(failure.code().isBlank() ? "" : failure.code() + ": ")
                .append(failure.message().strip());
            shown++;
        }
        return message.toString();
    }

    /** The CII that a Factur-X PDF made from {@code xml} carries. */
    static byte[] ciiForFacturx(byte[] xml) {
        return ciiForPdf(xml, FacturxConversionSupport::facturxSpecification);
    }

    /** The CII that a ZUGFeRD XRECHNUNG PDF made from {@code xml} carries. */
    static byte[] ciiForXRechnungPdf(byte[] xml) {
        return ciiForPdf(xml, FacturxConversionSupport::xrechnungSpecification);
    }

    /** {@code xml} as CII whose specification (BT-24) {@code specificationOf} decides; nothing else changes. */
    private static byte[] ciiForPdf(byte[] xml, java.util.function.UnaryOperator<String> specificationOf) {
        byte[] cii;
        if (FacturxXmlSupport.isUblSyntaxDocument(xml)) {
            String specification = PintSpecification.of(XmlSupport.parse(xml));
            if (PintSpecification.isPint(specification)) {
                // Refused here with the reason that names the PDF, not later with the one that names CII.
                specificationOf.apply(specification);
            }
            refuseLostUblContent(xml);
            cii = convertUblToCiiContent(Path.of("invoice.xml"), xml).xml();
        } else if (FacturxXmlSupport.isCiiSyntax(xml)) {
            cii = xml;
        } else {
            throw new FacturxException(FacturxException.Code.NOT_INVOICE, "A Factur-X PDF can be made from a CII invoice or a UBL invoice or credit note.");
        }
        Document document = XmlSupport.parse(cii);
        NodeList contexts = document.getElementsByTagNameNS("*", "GuidelineSpecifiedDocumentContextParameter");
        Element id = null;
        if (contexts.getLength() > 0) {
            NodeList ids = ((Element) contexts.item(0)).getElementsByTagNameNS("*", "ID");
            id = ids.getLength() > 0 ? (Element) ids.item(0) : null;
        }
        String declared = id == null ? "" : id.getTextContent().strip();
        String wanted = specificationOf.apply(declared);
        if (!wanted.equals(declared)) {
            id.setTextContent(wanted);
        }
        // Written again even without a change: the attached file is UTF-8 whatever the source's encoding was.
        byte[] changed = XmlSupport.serializeAsIs(document).getBytes(StandardCharsets.UTF_8);
        FacturxService.requireXmlWithinLimit(changed);
        return changed;
    }

    /**
     * en16931-ubl2cii leaves the invoice total VAT amount (BT-110) out of the CII when it is zero, as for an
     * exempt or reverse-charge invoice. A zero total is still the invoice's total: put the source's back,
     * in the invoice currency and with its decimals, unless the converted CII already has one.
     */
    static void restoreZeroTaxTotal(byte[] ublXml, CrossIndustryInvoiceType cii) {
        var transaction = cii.getSupplyChainTradeTransaction();
        var settlement = transaction == null ? null : transaction.getApplicableHeaderTradeSettlement();
        var summation = settlement == null ? null : settlement.getSpecifiedTradeSettlementHeaderMonetarySummation();
        if (summation == null) {
            return;
        }
        Element root = XmlSupport.parse(ublXml).getDocumentElement();
        String currency = "";
        Element total = null;
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && CBC_NS.equals(element.getNamespaceURI())
                && "DocumentCurrencyCode".equals(element.getLocalName())) {
                currency = element.getTextContent().trim();
            }
        }
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element taxTotal) || !CAC_NS.equals(taxTotal.getNamespaceURI())
                || !"TaxTotal".equals(taxTotal.getLocalName())) {
                continue;
            }
            for (Node part = taxTotal.getFirstChild(); part != null; part = part.getNextSibling()) {
                if (part instanceof Element amount && CBC_NS.equals(amount.getNamespaceURI())
                    && "TaxAmount".equals(amount.getLocalName())
                    && (total == null && currency.isEmpty() || currency.equals(amount.getAttribute("currencyID")))) {
                    total = amount;
                }
            }
        }
        if (total == null) {
            return;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(total.getTextContent().trim());
        } catch (NumberFormatException notAnAmount) {
            return;
        }
        String invoiceCurrency = currency;
        boolean hasTotal = summation.getTaxTotalAmount().stream().anyMatch(amount -> amount.getCurrencyID() == null
            || amount.getCurrencyID().isBlank() || amount.getCurrencyID().equals(invoiceCurrency));
        if (value.signum() != 0 || hasTotal) {
            return;
        }
        AmountType restored = new AmountType();
        restored.setValue(value);
        if (!currency.isEmpty()) {
            restored.setCurrencyID(currency);
        }
        summation.getTaxTotalAmount().add(restored);
    }

    static Path convertCiiToUbl(Path sourceInvoice, byte[] ciiXml) {
        CiiToUblResult result = convertCiiToUblContent(sourceInvoice, ciiXml);
        Path output = result.suggestedOutputPath();
        try {
            AtomicFileSupport.writeNew(output, staged -> Files.write(staged, result.xml()));
            return output;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.SAVE_UBL, "Could not save converted UBL: " + e.getMessage(), e);
        }
    }

    static CiiToUblResult convertCiiToUblContent(Path sourceInvoice, byte[] ciiXml) {
        FacturxService.requireXmlWithinLimit(ciiXml);
        if (!FacturxXmlSupport.isCiiSyntaxDocument(ciiXml)) {
            throw new FacturxException(FacturxException.Code.NOT_CII, "Cannot convert: XML is not CII syntax.");
        }

        Path source = sourceInvoice.toAbsolutePath();
        Path suggestedOutput = nextAvailablePath(ciiToUblOutputPath(source));
        Path tempInput = null;
        Path tempOutput = null;
        try {
            Path parent = source.getParent();
            tempInput = createSiblingTempFile(parent, ".facturx-cii2ubl-input-", ".xml");
            tempOutput = createSiblingTempFile(parent, ".facturx-cii2ubl-output-", ".xml");
            Files.write(tempInput, ciiXml, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            deleteQuietly(tempOutput);

            writeConvertedUbl(tempInput, tempOutput, isFranceCtcSource(ciiXml));
            if (!Files.exists(tempOutput) || Files.size(tempOutput) == 0) {
                throw new FacturxException(FacturxException.Code.UBL_MISSING, "The CII-to-UBL converter did not produce a UBL XML file.");
            }

            if (Files.size(tempOutput) > FacturxService.MAX_XML_BYTES) {
                throw new FacturxException(FacturxException.Code.XML_LIMIT, "Converted UBL exceeds the " + FacturxService.MAX_XML_BYTES / (1024 * 1024) + " MiB limit.");
            }
            return new CiiToUblResult(Files.readAllBytes(tempOutput), suggestedOutput);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.TO_UBL, "Could not convert CII to UBL: " + e.getMessage(), e);
        } finally {
            deleteQuietly(tempInput);
            deleteQuietly(tempOutput);
        }
    }

    /**
     * Whether a CII invoice belongs to the French e-invoicing (France CTC) context, the only one
     * whose rules need the converted UBL cleaned of unschemed and duplicate identifiers. The
     * cleaning removes data, so an invoice with no French marker keeps every identifier: its
     * guideline names France (the France CIUS, Factur-X EXTENDED-CTC-FR, the Flux 1 profiles), a
     * party is in France or has a French VAT number, or an identifier uses a French scheme
     * (0002 SIREN, 0009 SIRET, 0225 routing).
     */
    static boolean isFranceCtcSource(byte[] ciiXml) {
        Document document;
        try {
            document = XmlSupport.parse(ciiXml);
        } catch (FacturxException unreadable) {
            return false;
        }
        String guideline = safe(FacturxDocumentIdentitySupport.summarizeGuideline(document)).toLowerCase(Locale.ROOT);
        if (guideline.contains("peppol:france") || guideline.contains("cpro.gouv.fr")
            || guideline.contains("ctc-fr")) {
            return true;
        }
        return XmlSupport.count(document,
            "count(//*[local-name()='SellerTradeParty' or local-name()='BuyerTradeParty'"
                + " or local-name()='ShipToTradeParty' or local-name()='PayeeTradeParty'"
                + " or local-name()='SellerTaxRepresentativeTradeParty']"
                + "/*[local-name()='PostalTradeAddress']/*[local-name()='CountryID'][normalize-space(.)='FR'])") > 0
            || XmlSupport.count(document,
                "count(//*[local-name()='SpecifiedTaxRegistration']/*[local-name()='ID']"
                    + "[starts-with(normalize-space(.),'FR')])") > 0
            || XmlSupport.count(document,
                "count(//*[@schemeID='0002' or @schemeID='0009' or @schemeID='0225'])") > 0;
    }

    private static void writeConvertedUbl(Path input, Path output, boolean franceCtc) {
        ErrorList occurred = new ErrorList();
        Serializable ubl = new CIID16BToUBL21Converter().convertCIItoUBL(input.toFile(), occurred);
        if (occurred.containsAtLeastOneError()) {
            String details = occurred.isEmpty() ? "" : " " + occurred;
            throw new FacturxException(FacturxException.Code.UBL_ERRORS, "The CII-to-UBL converter reported errors." + details);
        }
        if (ubl instanceof oasis.names.specification.ubl.schema.xsd.invoice_21.InvoiceType invoice) {
            requireWritten(UBL21Marshaller.invoice()
                .setFormattedOutput(true)
                .write(invoice, output.toFile()), invoice.getInvoiceLineCount());
            if (franceCtc) {
                sanitizeConvertedUblForFranceCtc(output);
            }
            return;
        }
        if (ubl instanceof oasis.names.specification.ubl.schema.xsd.creditnote_21.CreditNoteType creditNote) {
            requireWritten(UBL21Marshaller.creditNote()
                .setFormattedOutput(true)
                .write(creditNote, output.toFile()), creditNote.getCreditNoteLineCount());
            if (franceCtc) {
                sanitizeConvertedUblForFranceCtc(output);
            }
            return;
        }
        String details = occurred.isEmpty() ? "" : " " + occurred;
        throw new FacturxException(FacturxException.Code.UNSUPPORTED_UBL, "The CII-to-UBL converter did not produce a supported UBL invoice or credit note." + details);
    }

    /** A UBL that breaks its schema is written only in part; Factur-X MINIMUM and BASIC WL have no lines at all. */
    private static void requireWritten(ESuccess written, int lines) {
        if (lines == 0) {
            throw new FacturxException(FacturxException.Code.NO_LINES, "UBL needs at least one invoice line, and this CII has none (as in Factur-X MINIMUM"
                + " and BASIC WL). No UBL was made.");
        }
        if (written.isFailure()) {
            throw new FacturxException(FacturxException.Code.UBL_SCHEMA, "The converted invoice does not fit the UBL schema. No UBL was made.");
        }
    }

    private static void sanitizeConvertedUblForFranceCtc(Path output) {
        try {
            Document document = XmlSupport.parse(Files.readAllBytes(output));
            if (removeFranceCtcUnschemedGlobalIds(document)) {
                writeXmlDocument(document, output);
            }
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.CTC_CLEANUP, "Could not clean converted UBL for France CTC compatibility: "
                + e.getMessage(), e);
        }
    }

    private static boolean removeFranceCtcUnschemedGlobalIds(Document document) {
        Element root = document.getDocumentElement();
        boolean changed = false;
        for (String[] path : FRANCE_CTC_SCHEMED_PARTY_ID_PATHS) {
            for (Element party : directCacPath(root, path)) {
                changed |= removeUnschemedAndDuplicatePartyIds(party);
            }
        }
        NodeList deliveryLocations = document.getElementsByTagNameNS(CAC_NS, "DeliveryLocation");
        List<Element> locations = new ArrayList<>();
        for (int i = 0; i < deliveryLocations.getLength(); i++) {
            Node node = deliveryLocations.item(i);
            if (node instanceof Element element) {
                locations.add(element);
            }
        }
        for (Element location : locations) {
            changed |= removeUnschemedAndDuplicateLocationIds(location);
        }
        return changed;
    }

    private static boolean removeUnschemedAndDuplicatePartyIds(Element party) {
        boolean changed = false;
        Set<String> seenSchemes = new HashSet<>();
        for (Element partyIdentification : directChildren(party, CAC_NS, "PartyIdentification")) {
            Element id = firstDirectChild(partyIdentification, CBC_NS, "ID");
            if (id == null) {
                continue;
            }
            String scheme = safe(id.getAttribute("schemeID")).trim();
            if (scheme.isBlank() || !seenSchemes.add(scheme)) {
                removeElement(partyIdentification);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean removeUnschemedAndDuplicateLocationIds(Element location) {
        boolean changed = false;
        Set<String> seenSchemes = new HashSet<>();
        for (Element id : directChildren(location, CBC_NS, "ID")) {
            String scheme = safe(id.getAttribute("schemeID")).trim();
            if (scheme.isBlank() || !seenSchemes.add(scheme)) {
                removeElement(id);
                changed = true;
            }
        }
        if (changed && !hasElementChildren(location) && safe(location.getTextContent()).isBlank()) {
            removeElement(location);
        }
        return changed;
    }

    private static List<Element> directCacPath(Element root, String... path) {
        List<Element> current = List.of(root);
        for (String segment : path) {
            List<Element> next = new ArrayList<>();
            for (Element element : current) {
                next.addAll(directChildren(element, CAC_NS, segment));
            }
            current = next;
            if (current.isEmpty()) {
                return current;
            }
        }
        return current;
    }

    private static List<Element> directChildren(Element parent, String namespace, String localName) {
        List<Element> children = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element
                && localName.equals(element.getLocalName())
                && namespace.equals(element.getNamespaceURI())) {
                children.add(element);
            }
        }
        return children;
    }

    private static Element firstDirectChild(Element parent, String namespace, String localName) {
        if (parent == null) {
            return null;
        }
        for (Element child : directChildren(parent, namespace, localName)) {
            return child;
        }
        return null;
    }

    private static boolean hasElementChildren(Element element) {
        NodeList nodes = element.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element) {
                return true;
            }
        }
        return false;
    }

    private static void removeElement(Element element) {
        Node parent = element.getParentNode();
        if (parent != null) {
            parent.removeChild(element);
        }
    }

    private static void writeXmlDocument(Document document, Path output) throws Exception {
        var transformer = XmlSupport.newSecureTransformerFactory().newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "3");
        transformer.transform(new DOMSource(document), new StreamResult(output.toFile()));
    }

    private static Path ciiToUblOutputPath(Path source) {
        Path filename = source.getFileName();
        String name = filename == null ? "invoice" : filename.toString();
        int dot = name.lastIndexOf('.');
        String base = dot <= 0 ? name : name.substring(0, dot);
        Path parent = source.getParent();
        Path outputName = Path.of(base + ".ubl.xml");
        return parent == null ? outputName : parent.resolve(outputName);
    }

    private static Path ublToCiiOutputPath(Path source) {
        Path filename = source.getFileName();
        String name = filename == null ? "invoice" : filename.toString();
        String lowerName = name.toLowerCase(Locale.ROOT);
        String base;
        if (lowerName.endsWith(".ubl.xml")) {
            base = name.substring(0, name.length() - ".ubl.xml".length());
        } else {
            int dot = name.lastIndexOf('.');
            base = dot <= 0 ? name : name.substring(0, dot);
        }
        Path parent = source.getParent();
        Path outputName = Path.of(base + ".cii.xml");
        return parent == null ? outputName : parent.resolve(outputName);
    }

    private static Path nextAvailablePath(Path preferred) {
        if (!Files.exists(preferred)) {
            return preferred;
        }

        String name = preferred.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot <= 0 ? name : name.substring(0, dot);
        String extension = dot <= 0 ? "" : name.substring(dot);
        Path parent = preferred.getParent();
        for (int suffix = 2; suffix < Integer.MAX_VALUE; suffix++) {
            Path candidateName = Path.of(stem + "-" + suffix + extension);
            Path candidate = parent == null ? candidateName : parent.resolve(candidateName);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new FacturxException(FacturxException.Code.OUTPUT_NAME, "Could not create a unique converted XML output filename.");
    }

    private static Path createSiblingTempFile(Path parent, String prefix, String suffix) throws IOException {
        return parent == null
            ? Files.createTempFile(prefix, suffix)
            : Files.createTempFile(parent, prefix, suffix);
    }

    private static void deleteQuietly(Path path) {
        AtomicFileSupport.deleteQuietly(path);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}

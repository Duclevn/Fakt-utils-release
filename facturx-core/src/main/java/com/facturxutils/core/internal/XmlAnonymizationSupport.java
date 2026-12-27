package com.facturxutils.core.internal;

import com.facturxutils.core.FacturxException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.transform.ErrorListener;
import javax.xml.transform.Templates;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Replaces the personal and commercial identity data of a CII or UBL invoice, for a copy that can
 * be shared (with a support desk, in a bug report or as a test file).
 *
 * <p>The replacement rules are the two XSLT 1.0 stylesheets of ph-redact
 * ({@code xslt/cii-anonymize.xslt}, {@code xslt/ubl-anonymize.xslt}): party names, addresses,
 * contacts, party and tax identifiers, bank accounts, document numbers, references, notes and
 * attached files are replaced; amounts, tax rates and categories, currencies, countries, dates,
 * quantities, item names and the profile identifiers stay. They run on Saxon, the processor the
 * rest of the application uses, so the JVM and the native image take the same path.</p>
 *
 * <p>The invoice is parsed with the hardened parser first, so a DTD or an external entity is
 * refused before the stylesheet sees it. Afterwards a check reads the main identity values of the
 * original (party names, identifiers, addresses, contacts, account numbers, invoice number) and
 * refuses the result if one is still there: a name, address, contact or account name anywhere as the
 * whole text of an element or attribute; an identifier (an element named {@code ...ID}, such as the
 * invoice number or a party, tax or endpoint ID) in the identity elements, since the same text may
 * also be a line or reference ID that the rules keep. Values that already carry the replacement
 * prefix ("ANONYMIZED") or are zero placeholders ("00000") are not checked, so an anonymized invoice can
 * be anonymized again.</p>
 */
public final class XmlAnonymizationSupport {
    /** The prefix the replacement values are built from ({@code ANONYMIZED-DOC-ID}, {@code Anonymized Party}). */
    public static final String PREFIX = "ANONYMIZED";

    private static final String CII_NAMESPACE = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";
    private static final String UBL_INVOICE_NAMESPACE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String UBL_CREDIT_NOTE_NAMESPACE =
        "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    /** The app's stylesheets; each imports the matching ph-redact one and overrides the VAT identifier. */
    private static final String CII_STYLESHEET = "anonymize-cii.xslt";
    private static final String UBL_STYLESHEET = "anonymize-ubl.xslt";
    /** The only stylesheets an import may load: ph-redact's two, from the class path. */
    private static final java.util.Map<String, String> IMPORTS = java.util.Map.of(
        "cii-anonymize.xslt", "/xslt/cii-anonymize.xslt",
        "ubl-anonymize.xslt", "/xslt/ubl-anonymize.xslt");
    /**
     * The numbers {@code anonymize-ubl.xslt} writes into an invoice of the United Arab Emirates, and the electronic
     * addresses it leaves there because they are the same for everyone.
     */
    private static final Set<String> UAE_NUMBERS = Set.of("100000000000003", "100000000000103", "1000000000",
        "9900000097", "9900000098", "9900000099");
    /** Shorter values (a line number, a one-letter code) can match by chance and say nothing about a party. */
    private static final int MIN_CHECKED_LENGTH = 3;

    /** The syntax of an invoice the stylesheets cover. */
    public enum Syntax {
        CII,
        UBL
    }

    private static final Object LOCK = new Object();
    private static Templates ciiTemplates;
    private static Templates ublTemplates;

    /**
     * The identity values of a CII invoice, by element: names, identifiers and addresses of every
     * trade party, its contacts, the payee account and the invoice number.
     */
    private static final List<String> CII_IDENTITY = List.of(
        "/*/*[local-name()='ExchangedDocument']/*[local-name()='ID']",
        "//*[substring(local-name(), string-length(local-name()) - 9) = 'TradeParty']"
            + "/*[local-name()='Name' or local-name()='ID' or local-name()='GlobalID']",
        "//*[local-name()='SpecifiedTaxRegistration']/*[local-name()='ID']",
        "//*[local-name()='SpecifiedLegalOrganization']/*[local-name()='ID' or local-name()='TradingBusinessName']",
        "//*[local-name()='URIUniversalCommunication']/*[local-name()='URIID']",
        "//*[local-name()='PostalTradeAddress']/*[local-name()='LineOne' or local-name()='LineTwo'"
            + " or local-name()='LineThree' or local-name()='CityName' or local-name()='PostcodeCode']",
        "//*[local-name()='DefinedTradeContact']/*[local-name()='PersonName' or local-name()='DepartmentName']",
        "//*[local-name()='EmailURIUniversalCommunication']/*[local-name()='URIID']",
        "//*[local-name()='TelephoneUniversalCommunication']/*[local-name()='CompleteNumber']",
        "//*[local-name()='PayeePartyCreditorFinancialAccount']/*[local-name()='IBANID'"
            + " or local-name()='ProprietaryID' or local-name()='AccountName']");

    /** The same identity values in UBL. */
    private static final List<String> UBL_IDENTITY = List.of(
        "/*/*[local-name()='ID']",
        "//*[local-name()='PartyName']/*[local-name()='Name']",
        "//*[local-name()='PartyLegalEntity']/*[local-name()='RegistrationName' or local-name()='CompanyID']",
        "//*[local-name()='PartyTaxScheme']/*[local-name()='CompanyID']",
        "//*[local-name()='Party']/*[local-name()='EndpointID']",
        "//*[local-name()='PartyIdentification']/*[local-name()='ID']",
        "//*[local-name()='PostalAddress' or local-name()='Address']/*[local-name()='StreetName'"
            + " or local-name()='AdditionalStreetName' or local-name()='CityName' or local-name()='PostalZone']",
        "//*[local-name()='AddressLine']/*[local-name()='Line']",
        "//*[local-name()='Contact']/*[local-name()='Name' or local-name()='Telephone'"
            + " or local-name()='ElectronicMail']",
        "//*[local-name()='PayeeFinancialAccount']/*[local-name()='ID' or local-name()='Name']");

    private XmlAnonymizationSupport() {
    }

    /** The syntax of a parsed invoice, or null when it is neither a CII invoice nor a UBL invoice or credit note. */
    public static Syntax syntaxOf(Document document) {
        Element root = document.getDocumentElement();
        String namespace = root.getNamespaceURI();
        String name = root.getLocalName();
        if (CII_NAMESPACE.equals(namespace) && "CrossIndustryInvoice".equals(name)) {
            return Syntax.CII;
        }
        if ((UBL_INVOICE_NAMESPACE.equals(namespace) && "Invoice".equals(name))
            || (UBL_CREDIT_NOTE_NAMESPACE.equals(namespace) && "CreditNote".equals(name))) {
            return Syntax.UBL;
        }
        return null;
    }

    /** Returns the anonymized invoice as UTF-8 XML. */
    public static byte[] anonymize(byte[] xml) {
        Document document = XmlSupport.parse(xml);
        Syntax syntax = syntaxOf(document);
        if (syntax == null) {
            throw new FacturxException(FacturxException.Code.ANONYMIZE_FORMAT, "Anonymize needs a CII invoice or a UBL invoice or credit note; "
                + "this XML is " + describeRoot(document.getDocumentElement()) + ".");
        }
        Map<String, Boolean> identity = identityValues(document, syntax);
        byte[] anonymized;
        try {
            Transformer transformer = templates(syntax).newTransformer();
            transformer.setErrorListener(QuietErrors.INSTANCE);
            transformer.setParameter("anonymization-prefix", PREFIX);
            ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(1024, xml.length));
            transformer.transform(new DOMSource(document), new StreamResult(output));
            anonymized = output.toByteArray();
        } catch (TransformerException e) {
            throw new FacturxException(FacturxException.Code.ANONYMIZE, "Could not anonymize the invoice: " + e.getMessage(), e);
        }
        Document result = XmlSupport.parse(anonymized);
        if (syntaxOf(result) != syntax) {
            throw new FacturxException(FacturxException.Code.ANONYMIZE_RESULT, "Could not anonymize the invoice: the result is not a " + syntax + " invoice.");
        }
        List<String> kept = keptValues(result, syntax, identity);
        if (!kept.isEmpty()) {
            // Never name the values: the message can end up in a bug report.
            throw new FacturxException(FacturxException.Code.IDENTITY_RETAINED, "Could not anonymize the invoice: " + kept.size()
                + (kept.size() == 1 ? " name, identifier or address was" : " names, identifiers or addresses were")
                + " not replaced, so no copy was made.");
        }
        return anonymized;
    }

    private static String describeRoot(Element root) {
        String name = root.getLocalName() == null ? root.getTagName() : root.getLocalName();
        String namespace = root.getNamespaceURI();
        return namespace == null || namespace.isBlank()
            ? "a " + name + " document"
            : "a " + name + " document (" + namespace + ")";
    }

    private static Templates templates(Syntax syntax) {
        synchronized (LOCK) {
            if (syntax == Syntax.CII) {
                if (ciiTemplates == null) {
                    ciiTemplates = compile(CII_STYLESHEET);
                }
                return ciiTemplates;
            }
            if (ublTemplates == null) {
                ublTemplates = compile(UBL_STYLESHEET);
            }
            return ublTemplates;
        }
    }

    private static Templates compile(String resource) {
        try (InputStream input = XmlAnonymizationSupport.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new FacturxException(FacturxException.Code.RULES_MISSING, "The anonymization rules are missing from the application ("
                    + resource + ").");
            }
            net.sf.saxon.TransformerFactoryImpl factory = new net.sf.saxon.TransformerFactoryImpl();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setErrorListener(QuietErrors.INSTANCE);
            factory.setURIResolver(XmlAnonymizationSupport::resolveImport);
            return factory.newTemplates(new StreamSource(input, "classpath:/" + resource));
        } catch (IOException | TransformerException e) {
            throw new FacturxException(FacturxException.Code.RULES_LOAD, "Could not load the anonymization rules: " + e.getMessage(), e);
        }
    }

    /** Loads one of ph-redact's stylesheets for an import; any other reference is refused. */
    private static javax.xml.transform.Source resolveImport(String href, String base) throws TransformerException {
        String resource = IMPORTS.get(href);
        InputStream input = resource == null ? null : XmlAnonymizationSupport.class.getResourceAsStream(resource);
        if (input == null) {
            throw new TransformerException("The anonymization rules may not load " + href + ".");
        }
        return new StreamSource(input, "classpath:" + resource);
    }

    /**
     * The original's identity values, trimmed, each mapped to true when it is an identifier (checked only
     * in the identity elements) and false when it is a name, address or contact (checked everywhere).
     * Short values (see {@link #MIN_CHECKED_LENGTH}) and values that already carry the replacement prefix
     * are left out.
     */
    static Map<String, Boolean> identityValues(Document document, Syntax syntax) {
        Map<String, Boolean> values = new LinkedHashMap<>();
        for (Node node : identityNodes(document, syntax)) {
            String value = node.getTextContent() == null ? "" : node.getTextContent().strip();
            if (value.length() < MIN_CHECKED_LENGTH || isReplacement(value)) {
                continue;
            }
            String name = node.getLocalName() == null ? node.getNodeName() : node.getLocalName();
            boolean identifier = name.endsWith("ID") && !value.contains("@");
            // A value that is both an identifier and a name somewhere is checked everywhere.
            values.merge(value, identifier, Boolean::logicalAnd);
        }
        return values;
    }

    /** A value the rules write: it carries the prefix, or it is a placeholder (postcode, phone number, UAE number). */
    private static boolean isReplacement(String value) {
        return value.toUpperCase(Locale.ROOT).contains(PREFIX.toUpperCase(Locale.ROOT))
            || UAE_NUMBERS.contains(value)
            || value.chars().allMatch(c -> c == '0' || c == '+' || c == '-' || c == '(' || c == ')'
                || c == '.' || Character.isWhitespace(c));
    }

    private static List<Node> identityNodes(Document document, Syntax syntax) {
        List<Node> found = new java.util.ArrayList<>();
        var xpath = XPathFactory.newInstance().newXPath();
        for (String expression : syntax == Syntax.CII ? CII_IDENTITY : UBL_IDENTITY) {
            try {
                NodeList nodes = (NodeList) xpath.evaluate(expression, document, XPathConstants.NODESET);
                for (int index = 0; index < nodes.getLength(); index++) {
                    found.add(nodes.item(index));
                }
            } catch (Exception e) {
                throw new FacturxException(FacturxException.Code.ANONYMIZE_READ, "Could not read the invoice for anonymization: " + e.getMessage(), e);
            }
        }
        return found;
    }

    /**
     * The identity values still in the result: a name, address or contact as the whole text of any element
     * or attribute; an identifier as the text of an identity element.
     */
    private static List<String> keptValues(Document result, Syntax syntax, Map<String, Boolean> identity) {
        if (identity.isEmpty()) {
            return List.of();
        }
        Set<String> anywhere = new LinkedHashSet<>();
        Set<String> identifiers = new LinkedHashSet<>();
        identity.forEach((value, identifier) -> (identifier ? identifiers : anywhere).add(value));
        Set<String> kept = new LinkedHashSet<>();
        if (!anywhere.isEmpty()) {
            collectKept(result.getDocumentElement(), anywhere, kept);
        }
        for (Node node : identityNodes(result, syntax)) {
            String value = node.getTextContent() == null ? "" : node.getTextContent().strip();
            if (identifiers.contains(value)) {
                kept.add(value);
            }
        }
        return List.copyOf(kept);
    }

    private static void collectKept(Node node, Set<String> identity, Set<String> kept) {
        if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
            String text = node.getNodeValue();
            if (text != null && identity.contains(text.strip())) {
                kept.add(text.strip());
            }
            return;
        }
        NamedNodeMap attributes = node.getAttributes();
        if (attributes != null) {
            for (int index = 0; index < attributes.getLength(); index++) {
                Attr attribute = (Attr) attributes.item(index);
                if (identity.contains(attribute.getValue().strip())) {
                    kept.add(attribute.getValue().strip());
                }
            }
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            collectKept(child, identity, kept);
        }
    }

    /** Stylesheet warnings and recoverable errors stay quiet; a fatal error is thrown to the caller. */
    private static final class QuietErrors implements ErrorListener {
        static final QuietErrors INSTANCE = new QuietErrors();

        @Override
        public void warning(TransformerException exception) {
        }

        @Override
        public void error(TransformerException exception) {
        }

        @Override
        public void fatalError(TransformerException exception) throws TransformerException {
            throw exception;
        }
    }
}

package com.facturxutils.core.internal;

import com.facturxutils.core.FacturxException;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.w3c.dom.Document;

public final class XmlSupport {
    private static final ThreadLocal<XPathFactory> XPATH_FACTORY =
        ThreadLocal.withInitial(XPathFactory::newInstance);

    private XmlSupport() {
    }

    /**
     * Parses XML using the hardened parser and serializes it as editable UTF-8 text.
     * This deliberately preserves the original bytes elsewhere; it only normalizes
     * the editor representation.
     */
    public static String decode(byte[] xml) {
        return serialize(parse(xml), false);
    }

    /**
     * Returns a small, encoding-aware prefix for attachment discovery. XML's
     * byte-order mark (and the standard UTF-16/UTF-32 byte signatures) is
     * sufficient to avoid treating a valid non-UTF-8 document as binary data.
     * A malformed document falls back to UTF-8 so callers can still inspect a
     * useful diagnostic prefix before attempting the hardened parser.
     */
    public static String decodePrefix(byte[] xml, int maxCharacters) {
        if (xml == null || maxCharacters <= 0) {
            return "";
        }
        try {
            String normalized = decode(xml);
            return normalized.substring(0, Math.min(maxCharacters, normalized.length()));
        } catch (FacturxException ignored) {
            return new String(xml, 0, Math.min(xml.length, maxCharacters), StandardCharsets.UTF_8);
        }
    }

    public static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new QuietErrorHandler());
            return builder.parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.MALFORMED_XML, "XML is not well-formed: " + e.getMessage(), e);
        }
    }

    public static String text(Document document, String expression) {
        try {
            Object result = XPATH_FACTORY.get().newXPath()
                .evaluate(expression, document, XPathConstants.STRING);
            return result == null ? "" : result.toString().trim();
        } catch (Exception e) {
            return "";
        }
    }

    public static int count(Document document, String expression) {
        try {
            Double result = (Double) XPATH_FACTORY.get().newXPath()
                .evaluate(expression, document, XPathConstants.NUMBER);
            return result == null ? 0 : result.intValue();
        } catch (Exception e) {
            return 0;
        }
    }

    public static String prettyPrint(byte[] xml) {
        try {
            Document document = parse(xml);
            return serialize(document, true);
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.FORMAT_XML, "Could not format XML: " + e.getMessage(), e);
        }
    }

    /** A document built in memory as indented UTF-8 text with its XML declaration. */
    public static String serializeIndented(Document document) {
        return serialize(document, true);
    }

    /** A document as UTF-8 text with its XML declaration and its own white space. */
    public static String serializeAsIs(Document document) {
        return serialize(document, false);
    }

    /** An empty namespace-aware document to build in memory. */
    public static Document newDocument() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            return factory.newDocumentBuilder().newDocument();
        } catch (ParserConfigurationException e) {
            throw new FacturxException(FacturxException.Code.CREATE_XML, "Could not create an XML document: " + e.getMessage(), e);
        }
    }

    private static String serialize(Document document, boolean indent) {
        try {
            var transformer = newSecureTransformerFactory().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
            if (indent) {
                transformer.setOutputProperty(OutputKeys.INDENT, "yes");
                transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            }
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(document), new StreamResult(writer));
            return writer.toString();
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.NORMALIZE_XML, "Could not normalize XML: " + e.getMessage(), e);
        }
    }

    /** The one hardened serializer factory: secure processing, no external DTD or stylesheet access. */
    public static TransformerFactory newSecureTransformerFactory() throws TransformerConfigurationException {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setTransformerAttribute(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
        setTransformerAttribute(factory, XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
        return factory;
    }

    private static void setTransformerAttribute(TransformerFactory factory, String name, String value) {
        try {
            factory.setAttribute(name, value);
        } catch (IllegalArgumentException ignored) {
            // The JDK transformer supports these properties; retain compatibility with providers that do not.
        }
    }

    private static final class QuietErrorHandler implements ErrorHandler {
        @Override
        public void warning(SAXParseException exception) {
        }

        @Override
        public void error(SAXParseException exception) throws SAXException {
            throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXException {
            throw exception;
        }
    }
}

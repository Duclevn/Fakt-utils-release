package com.facturxutils.core;

import com.helger.diagnostics.error.IError;
import com.helger.phive.api.executor.IValidationExecutor;
import com.helger.phive.xml.source.IValidationSourceXML;
import com.helger.phive.xml.xsd.ValidationExecutorXSD;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.xml.transform.dom.DOMSource;
import javax.xml.validation.Validator;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Finds the element of each XSD error. phive validates the parsed document, which has no line
 * numbers, and reports only the source's name. The schema validator does know the element it is at,
 * so a document that failed its schema is checked once more with a handler that asks for it.
 */
final class SchemaErrorLocator {
    private static final String CURRENT_ELEMENT = "http://apache.org/xml/properties/dom/current-element-node";

    private record Located(String message, String path) {
    }

    private SchemaErrorLocator() {
    }

    /**
     * The path of the element each error is about, in the order of {@code errors}; an empty text where
     * it is not known. The second run must report the same errors in the same order: a path is used only
     * for an error with the same message.
     */
    static List<String> locate(
        IValidationExecutor<IValidationSourceXML> executor, Document document, List<IError> errors) {

        List<Located> located = executor instanceof ValidationExecutorXSD xsd ? validate(xsd, document) : List.of();
        List<String> paths = new ArrayList<>(Collections.nCopies(errors.size(), ""));
        if (located.size() != errors.size()) {
            return paths;
        }
        for (int index = 0; index < paths.size(); index++) {
            String text = errors.get(index).getErrorText(Locale.ENGLISH);
            Located found = located.get(index);
            // phive puts "[SAX] " before the schema validator's own message.
            if (text != null && !found.message().isBlank() && text.contains(found.message())) {
                paths.set(index, found.path());
            }
        }
        return paths;
    }

    private static List<Located> validate(ValidationExecutorXSD executor, Document document) {
        List<Located> located = new ArrayList<>();
        try {
            Validator validator = executor.getSchemaProvider().get().newValidator();
            validator.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) throws SAXException {
                    add(exception);
                }

                @Override
                public void error(SAXParseException exception) throws SAXException {
                    add(exception);
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    add(exception);
                }

                private void add(SAXParseException exception) throws SAXException {
                    String message = exception.getMessage();
                    located.add(new Located(message == null ? "" : message,
                        validator.getProperty(CURRENT_ELEMENT) instanceof Element element ? path(element) : ""));
                }
            });
            validator.validate(new DOMSource(document));
            return located;
        } catch (Exception e) {
            // The finding itself is already reported; it only stays without a place in the XML.
            return List.of();
        }
    }

    /** The element's path as the Schematron findings write it: {@code /ubl:Invoice[1]/cbc:ID[1]}. */
    private static String path(Element element) {
        StringBuilder path = new StringBuilder();
        for (Node node = element; node instanceof Element current; node = node.getParentNode()) {
            String namespace = current.getNamespaceURI();
            path.insert(0, (namespace == null
                ? "/" + current.getLocalName()
                : "/*:" + current.getLocalName() + "[namespace-uri()='" + namespace + "']")
                + "[" + position(current) + "]");
        }
        return ValidationLocation.normalize(path.toString());
    }

    private static int position(Element element) {
        int position = 1;
        for (Node node = element.getPreviousSibling(); node != null; node = node.getPreviousSibling()) {
            if (node instanceof Element sibling && element.getLocalName().equals(sibling.getLocalName())
                && Objects.equals(element.getNamespaceURI(), sibling.getNamespaceURI())) {
                position++;
            }
        }
        return position;
    }
}

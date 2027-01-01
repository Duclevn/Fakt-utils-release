package com.facturxutils.core.internal;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Builds the XML of a test invoice, element by element in the order of its schema. */
abstract class XmlWriter {
    private final Document document = XmlSupport.newDocument();
    private final String childNamespace;

    /** {@code childNamespace} is null where only the root element has a namespace. */
    XmlWriter(String childNamespace) {
        this.childNamespace = childNamespace;
    }

    final Element root(String namespace, String qualifiedName) {
        Element root = document.createElementNS(namespace, qualifiedName);
        int colon = qualifiedName.indexOf(':');
        root.setAttributeNS("http://www.w3.org/2000/xmlns/",
            colon < 0 ? "xmlns" : "xmlns:" + qualifiedName.substring(0, colon), namespace);
        document.appendChild(root);
        return root;
    }

    final byte[] bytes() {
        return XmlSupport.serializeIndented(document).getBytes(StandardCharsets.UTF_8);
    }

    final Element group(Element parent, String name) {
        Element element = document.createElementNS(childNamespace, name);
        parent.appendChild(element);
        return element;
    }

    final Element text(Element parent, String name, String value) {
        Element element = group(parent, name);
        element.setTextContent(value);
        return element;
    }

    final Element amount(Element parent, String name, BigDecimal value) {
        return text(parent, name, value.toPlainString());
    }
}

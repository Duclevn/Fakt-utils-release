package com.facturxutils.core.internal;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class XmlSupportTest {
    @Test
    void prettyPrintParsesAndSerializesTheDocumentOnce() {
        byte[] xml = "<root><child>value</child></root>".getBytes(StandardCharsets.UTF_8);

        String formatted = XmlSupport.prettyPrint(xml);

        assertTrue(formatted.contains("<root>"));
        assertTrue(formatted.contains("<child>value</child>"));
        assertTrue(formatted.contains("\n"));
    }
}

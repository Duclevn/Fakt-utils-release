package com.facturxutils.core;

import java.util.Objects;

/** A standalone XML invoice opened without validation, with the editor analysis of the same parse. */
public record OpenedXmlInvoice(FacturxDocument document, XmlInvoiceAnalysis analysis) {
    public OpenedXmlInvoice {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(analysis, "analysis");
    }
}

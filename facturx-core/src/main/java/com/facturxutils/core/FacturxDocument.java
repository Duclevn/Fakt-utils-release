package com.facturxutils.core;

import java.nio.file.Path;

public record FacturxDocument(
    Path sourcePath,
    InvoiceSourceType sourceType,
    int pdfPageCount,
    byte[] originalXml,
    String originalXmlText,
    InvoiceSummary summary,
    ValidationReport validationReport,
    String vesId
) {
    public FacturxDocument {
        originalXml = originalXml == null ? null : originalXml.clone();
    }

    @Override
    public byte[] originalXml() {
        return originalXml == null ? null : originalXml.clone();
    }

    public boolean hasPdfView() {
        return sourceType == InvoiceSourceType.PDF;
    }

    public String formatName() {
        if (sourceType == InvoiceSourceType.XML) {
            return "Standalone XML";
        }
        String profile = summary == null ? "" : summary.profileName();
        if (profile.startsWith("Factur-X")) {
            // Factur-X and ZUGFeRD (from 2.1) are one format under two names, French and German.
            return "Factur-X / ZUGFeRD hybrid PDF";
        }
        if (profile.startsWith("ZUGFeRD")) {
            return "ZUGFeRD hybrid PDF";
        }
        if (profile.startsWith("XRechnung")) {
            return "XRechnung hybrid PDF";
        }
        return "Hybrid PDF invoice";
    }
}

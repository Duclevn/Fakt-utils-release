package com.facturxutils.core;

import com.facturxutils.core.internal.VesRegistries;
import com.helger.kaltblut.core.extract.HybridExtractor;
import com.helger.kaltblut.core.source.HybridLimits;
import com.helger.kaltblut.core.source.HybridSource;
import com.helger.kaltblut.core.source.IHybridSource;
import com.helger.kaltblut.core.validate.EHybridSeverity;
import com.helger.kaltblut.core.validate.EHybridValidationLayerKind;
import com.helger.kaltblut.core.validate.HybridFinding;
import com.helger.kaltblut.core.validate.HybridValidationLayer;
import com.helger.kaltblut.core.validate.HybridValidationResult;
import com.helger.kaltblut.core.validate.HybridValidator;
import java.io.IOException;
import java.nio.file.Path;

final class KaltblutHybridSupport {
    private static final int MAX_ATTACHMENT_COUNT = 100;
    private static final HybridLimits LIMITS = new HybridLimits(
        FacturxService.MAX_SOURCE_FILE_BYTES,
        FacturxService.MAX_SOURCE_FILE_BYTES,
        FacturxService.MAX_SOURCE_FILE_BYTES,
        MAX_ATTACHMENT_COUNT);

    private KaltblutHybridSupport() {
    }

    static byte[] extractInvoiceXml(Path pdf) throws IOException {
        BoundedPdfStream.requireAttachmentsWithinLimits(pdf);
        byte[] xml = HybridExtractor.extractInvoiceXml(source(pdf), LIMITS);
        if (xml != null) {
            FacturxService.requireXmlWithinLimit(xml);
        }
        return xml;
    }

    /**
     * The hybrid container rules as an invoice's recipient applies them: the rule set in force on the
     * reference day (ZUGFeRD 2.6 / Factur-X 1.10 from 2027-01-04), with the French and German rules
     * when seller and buyer are in the same one of those countries (read from the embedded XML), and
     * for a German domestic invoice the relaxation BR-FX-DE-03 allows.
     */
    static ValidationReport validate(Path pdf) throws IOException {
        return validate(pdf, true);
    }

    /**
     * As {@link #validate(Path)}; {@code germanRelaxation} false holds a German domestic invoice to
     * every rule, as the PDFs this application makes are tested.
     */
    static ValidationReport validate(Path pdf, boolean germanRelaxation) throws IOException {
        BoundedPdfStream.requireAttachmentsWithinLimits(pdf);
        IHybridSource source = source(pdf);
        HybridValidator validator = new HybridValidator();
        validator.getSettings()
            .setLimits(LIMITS)
            .setReadXmlContext(true)
            .setReferenceDate(VesRegistries.referenceDate())
            .setApplyDeDowngrade(germanRelaxation);
        HybridValidationResult result = validator.validate(source);

        ValidationReport report = new ValidationReport();
        for (HybridValidationLayer layer : result.getAllLayers()) {
            String artefact = artefact(layer.getKind());
            for (HybridFinding finding : layer.getAllFindings()) {
                String location = ValidationLocation.normalize(finding.getLocation());
                report.add(
                    severity(finding.getSeverity()),
                    ValidationLayer.KALTBLUT,
                    finding.getRuleID(),
                    finding.getMessage(),
                    location,
                    artefact,
                    new ValidationIssueDetails(pdf.toString(), "", layer.getDisplayName()));
            }
        }
        return report;
    }

    private static IHybridSource source(Path pdf) {
        return HybridSource.fromPath(pdf.toAbsolutePath());
    }

    private static Severity severity(EHybridSeverity severity) {
        return switch (severity) {
            case ERROR -> Severity.ERROR;
            case WARNING -> Severity.WARNING;
            case INFORMATION -> Severity.INFO;
        };
    }

    private static String artefact(EHybridValidationLayerKind kind) {
        return switch (kind) {
            case BR_HYBRID -> "Kaltblut BR-HYBRID";
            case PDF_A3 -> "Kaltblut veraPDF PDF/A";
        };
    }
}

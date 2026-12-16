package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoreValueTypesTest {
    @Test
    void facturxDocumentDefensivelyCopiesOriginalXml() {
        byte[] source = {1, 2, 3};
        FacturxDocument document = new FacturxDocument(
            Path.of("invoice.xml"), InvoiceSourceType.XML, 0, source, "", null, null, "");

        source[0] = 9;
        byte[] returned = document.originalXml();
        returned[1] = 9;

        assertArrayEquals(new byte[] {1, 2, 3}, document.originalXml());
    }

    @Test
    void validationReportPublishesImmutableSnapshots() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.WARNING, ValidationLayer.XML, "FIRST", "First issue");
        List<ValidationIssue> snapshot = report.issues();

        report.add(Severity.FATAL, ValidationLayer.XML, "SECOND", "Second issue");

        assertEquals(1, snapshot.size());
        assertEquals(2, report.issues().size());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.clear());
    }

    @Test
    void validationReportPreservesTechnicalDetailsWhenMerged() {
        ValidationReport source = new ValidationReport();
        source.add(
            Severity.FATAL,
            ValidationLayer.PHIVE,
            "BR-CL-08",
            "Invalid subject code.",
            "/rsm:CrossIndustryInvoice/ram:SubjectCode[1]",
            "EN16931-CII-validation.xslt",
            new ValidationIssueDetails("invoice.xml", "normalize-space(.) = ('AAI', 'AAB')", "fatal"));

        ValidationReport target = new ValidationReport();
        target.addAll(source);

        ValidationIssue copiedIssue = target.issues().getFirst();
        assertEquals("invoice.xml", target.detailsFor(copiedIssue).sourceLocation());
        assertEquals("normalize-space(.) = ('AAI', 'AAB')", target.detailsFor(copiedIssue).test());
        assertEquals("fatal", target.detailsFor(copiedIssue).role());
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.InvoiceSourceType;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.SaveResult;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.desktop.worker.WorkerResult;
import com.facturxutils.desktop.worker.WorkerResultAdapter;

import org.junit.jupiter.api.Test;

import com.facturxutils.core.FacturxService;
import com.facturxutils.core.PeppolService;

class SaveAnywayReloadTest {
    private static final byte[] MALFORMED =
        "<Invoice xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:Invoice-2\"><".getBytes(StandardCharsets.UTF_8);

    @Test
    void codedWorkerFailureOnReopenKeepsTheWrittenPdfAndItsReport() {
        Path path = Path.of("saved.pdf");
        SaveResult result = new SaveResult(path, new ValidationReport());
        var source = new FacturxDocument(path, InvoiceSourceType.PDF, 2, new byte[0], "",
            InvoiceSummary.empty(), result.validationReport(), "");
        var failure = WorkerResult.failed("inspect", "CORE_MALFORMED_XML", "Malformed XML");
        var saved = FacturxDesktopApp.reopenSavedDocument(source, MALFORMED, result, output -> {
            assertEquals(path, output);
            WorkerResultAdapter.validationReport(failure);
            throw new AssertionError();
        }, fallback -> new FacturxDesktopApp.LoadedDocument(fallback, null, "", ""));
        assertEquals(result, saved.result());
        assertEquals(2, saved.loaded().document().pdfPageCount());
        org.junit.jupiter.api.Assertions.assertArrayEquals(MALFORMED, saved.loaded().document().originalXml());
        assertEquals(Messages.text("saved.file.could.not.be.parsed.for"), saved.reloadWarning());
    }

    @Test
    void xmlSavedAnywayThatIsNotWellFormedFallsBackInsteadOfFailingTheSave() {
        FacturxService service = new FacturxService();
        PeppolService peppol = new PeppolService();

        // The steps of preparing a reopened document that parse the XML again.
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> service.analyzeXml(MALFORMED).toString(), () -> "unparsed"));
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> peppol.determineProcessIdentifier(MALFORMED), () -> "unparsed"));
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> peppol.determineDocumentTypeIdentifier(MALFORMED), () -> "unparsed"));
    }

    @Test
    void aDocumentThatParsesIsPreparedAsUsual() {
        assertEquals("prepared", FacturxDesktopApp.preparedOrUnparsed(() -> "prepared", () -> "unparsed"));
    }
}

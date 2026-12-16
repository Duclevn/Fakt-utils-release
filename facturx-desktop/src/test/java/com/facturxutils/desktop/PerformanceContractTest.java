package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResultAdapter;
import com.facturxutils.desktop.worker.WorkerStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Stable correctness contracts for the synthetic performance inputs and probe. */
class PerformanceContractTest {
    @TempDir
    private Path temporaryDirectory;

    @Test
    void generatedFixturesAreSyntheticParseableAndDigestProtected() throws Exception {
        PerformanceFixtureFactory.FixtureSet fixtures = PerformanceFixtureFactory.create(temporaryDirectory);

        assertEquals(PerformanceFixtureFactory.TOKEN, fixtures.correctnessToken());
        assertTrue(Files.size(fixtures.cii()) > 0);
        assertTrue(Files.size(fixtures.ubl()) > 0);
        assertTrue(Files.size(fixtures.pdf()) > 0);
        assertEquals(fixtures.fixtureDigest(), PerformanceFixtureFactory.load(temporaryDirectory).fixtureDigest());

        FacturxService service = new FacturxService();
        FacturxDocument cii = service.openWithoutValidation(fixtures.cii());
        FacturxDocument ubl = service.openWithoutValidation(fixtures.ubl());
        assertNotNull(cii.summary());
        assertNotNull(ubl.summary());
        assertTrue(service.extractPrimaryXml(fixtures.pdf()).length > 0);
        assertFalse(service.analyzeXml(Files.readAllBytes(fixtures.cii())).ubl());
        assertTrue(service.analyzeXml(Files.readAllBytes(fixtures.ubl())).ubl());
    }

    @Test
    void hybridPdfIsOnePageAndRendererCapIsObservable() throws Exception {
        PerformanceFixtureFactory.FixtureSet fixtures = PerformanceFixtureFactory.create(temporaryDirectory);
        try (PDDocument document = Loader.loadPDF(fixtures.pdf().toFile())) {
            assertEquals(1, document.getNumberOfPages());
        }
        assertTrue(PdfPagePreview.cappedRenderDpi(612, 792, 300) < 300);
        assertTrue(PdfPagePreview.cappedRenderDpi(612, 792, 300) > 1);
    }

    @Test
    void hybridPdfInspectionReturnsDocumentMetadataFromIsolatedWorker() throws Exception {
        PerformanceFixtureFactory.FixtureSet fixtures = PerformanceFixtureFactory.create(temporaryDirectory);
        String jobsProperty = "peppolutils.worker.jobsDir";
        String previous = System.getProperty(jobsProperty);
        System.setProperty(jobsProperty, temporaryDirectory.resolve("inspection-jobs").toString());
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            WorkerRequest request = new WorkerRequest(
                WorkerOperation.INSPECT_PDF,
                new byte[0],
                null,
                fixtures.pdf().getFileName().toString(),
                fixtures.pdf().getFileName().toString(),
                ValidationProfile.DEFAULT);
            var result = client.execute(request, fixtures.pdf());

            assertEquals(WorkerStatus.SUCCESS, result.status());
            FacturxDocument document = WorkerResultAdapter.openedPdf(result, fixtures.pdf());
            assertEquals(1, document.pdfPageCount());
            assertArrayEquals(Files.readAllBytes(fixtures.cii()), document.originalXml());
            assertNotNull(document.summary());

            String utf16Text = Files.readString(fixtures.cii(), StandardCharsets.UTF_8)
                .replace("encoding=\"UTF-8\"", "encoding=\"UTF-16\"")
                .replace("Synthetic seller", "München Verkäufer");
            Path utf16Pdf = temporaryDirectory.resolve("fixture-hybrid-utf16.pdf");
            PerformanceFixtureFactory.writeHybridPdf(
                utf16Pdf, utf16Text.getBytes(StandardCharsets.UTF_16));
            WorkerRequest utf16Request = new WorkerRequest(
                WorkerOperation.INSPECT_PDF,
                new byte[0],
                null,
                utf16Pdf.getFileName().toString(),
                utf16Pdf.getFileName().toString(),
                ValidationProfile.DEFAULT);
            var utf16Result = client.execute(utf16Request, utf16Pdf);
            FacturxDocument utf16Document = WorkerResultAdapter.openedPdf(utf16Result, utf16Pdf);
            assertTrue(utf16Document.originalXmlText().contains("München Verkäufer"));
        } finally {
            if (previous == null) {
                System.clearProperty(jobsProperty);
            } else {
                System.setProperty(jobsProperty, previous);
            }
        }
    }

    @Test
    void prepareProbeEmitsStableMachineSchemaWithoutFixturePaths() throws Exception {
        PerformanceFixtureFactory.create(temporaryDirectory);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream previous = System.out;
        try {
            System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
            PerformanceProbe.main(new String[] {
                "--command", "prepare", "--fixture-root", temporaryDirectory.toString()
            });
        } finally {
            System.setOut(previous);
        }
        var result = new ObjectMapper().readTree(bytes.toString(StandardCharsets.UTF_8));
        assertEquals(1, result.path("schemaVersion").asInt());
        assertEquals("ok", result.path("status").asText());
        assertEquals(PerformanceFixtureFactory.TOKEN, result.path("correctnessToken").asText());
        assertFalse(bytes.toString(StandardCharsets.UTF_8).contains(temporaryDirectory.toString()));
    }

    @Test
    void percentileAggregationIsDeterministicAndBounded() {
        List<Double> values = List.of(9.0, 1.0, 5.0, 3.0, 7.0, 11.0, 13.0);

        assertEquals(7.0, PerformanceStatistics.median(values));
        assertEquals(13.0, PerformanceStatistics.p95(values));
        assertEquals(13.0, PerformanceStatistics.maximum(values));
        assertTrue(PerformanceStatistics.percentile(values, 0) >= 1.0);
        assertThrows(IllegalArgumentException.class,
            () -> PerformanceStatistics.percentile(List.of(), 0.5));
    }
}

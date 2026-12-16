package com.facturxutils.desktop.worker;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.RuleSetVersions;
import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.time.LocalDate;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvoiceWorkerClientTest {
    private static final String JOBS_PROPERTY = "peppolutils.worker.jobsDir";

    @TempDir
    Path temporaryDirectory;

    private String previousJobsDirectory;

    @BeforeEach
    void isolateJobs() {
        previousJobsDirectory = System.getProperty(JOBS_PROPERTY);
        System.setProperty(JOBS_PROPERTY, temporaryDirectory.resolve("worker-jobs").toString());
    }

    @AfterEach
    void restoreJobs() {
        if (previousJobsDirectory == null) {
            System.clearProperty(JOBS_PROPERTY);
        } else {
            System.setProperty(JOBS_PROPERTY, previousJobsDirectory);
        }
    }

    @Test
    void aFinishedWorkerTreeLeavesThisProcessAndOlderProcessesAlone() {
        // Once a worker has exited, its tree comes from parent PIDs, which Windows reuses: the
        // tree of a reused PID can hold older processes, this test JVM among them. This JVM's
        // parent stands in for such a PID.
        ProcessHandle self = ProcessHandle.current();
        ProcessHandle parent = self.parent().orElse(null);
        Assumptions.assumeTrue(parent != null, "this JVM has no visible parent process");
        Assumptions.assumeTrue(parent.descendants().anyMatch(handle -> handle.pid() == self.pid()),
            "the parent's tree does not list this JVM");
        Process standIn = new Process() {
            @Override
            public OutputStream getOutputStream() {
                return OutputStream.nullOutputStream();
            }

            @Override
            public InputStream getInputStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public InputStream getErrorStream() {
                return InputStream.nullInputStream();
            }

            @Override
            public int waitFor() {
                return 0;
            }

            @Override
            public int exitValue() {
                return 0;
            }

            @Override
            public boolean isAlive() {
                return false;
            }

            @Override
            public void destroy() {
            }

            @Override
            public ProcessHandle toHandle() {
                return parent;
            }
        };
        Instant launched = Instant.now();

        List<ProcessHandle> tree = InvoiceWorkerClient.workerDescendants(
            new InvoiceWorkerClient.LaunchedWorker(standIn, launched));

        assertTrue(tree.stream().noneMatch(handle -> handle.pid() == self.pid()));
        assertTrue(tree.stream().allMatch(handle -> handle.info().startInstant()
            .map(start -> !start.isBefore(launched)).orElse(false)));
    }

    @Test
    void validatesMalformedXmlInIsolatedJvmAndPreservesFindingFields() {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.SUCCESS, result.status());
        assertTrue(result.outputs().isEmpty());
        assertTrue(result.validationReport().hasFatalErrors());
        assertEquals(ValidationLayer.XML,
            result.validationReport().issues().getFirst().layer());
        assertEquals("XML-MALFORMED",
            result.validationReport().issues().getFirst().code());
    }

    @Test
    void runsWhenTheJobDirectoryNameHasCharactersOutsideTheWindowsCodePage() throws Exception {
        // A command-line argument reaches a Windows child process through the ANSI code
        // page, so characters it lacks (for example Vietnamese letters in a user profile
        // name) turn into '?': the worker was handed a path that does not exist. The job
        // directory is passed as the working directory instead.
        Path unicodeJobs = temporaryDirectory.resolve("Profil Đức ế 日本").resolve("worker-jobs");
        System.setProperty(JOBS_PROPERTY, unicodeJobs.toString());
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.SUCCESS, result.status(), result.message());
        assertEquals("XML-MALFORMED", result.validationReport().issues().getFirst().code());
    }

    @Test
    void preservesLongValidationMessageWithinAuthenticatedResponseLimit() throws Exception {
        String longMessage = "validation detail ".repeat(2_000);
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-FR-LONG", longMessage,
            "/Invoice", "france.sch", new ValidationIssueDetails("invoice.xml", "test", "error"),
            "guidance");

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerProtocol.writeResponse(job.path(), WorkerProtocol.responseFromReports("long-finding", report));
            WorkerProtocol.ResponseFile decoded = WorkerProtocol.readVerifiedResponse(job.path());
            var issue = decoded.validationReport.issues().getFirst();
            assertEquals(longMessage, issue.message());
            assertEquals(new ValidationIssueDetails("invoice.xml", "test", "error"),
                decoded.validationReport.detailsFor(issue));
            assertEquals("guidance", decoded.validationReport.guidanceFor(issue));
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void oversizedReportIsTrimmedAndKeepsEveryBlockingFinding() throws Exception {
        ValidationReport report = new ValidationReport();
        String message = "validation detail ".repeat(800);
        for (int index = 0; index < 1_000; index++) {
            report.add(Severity.WARNING, ValidationLayer.PHIVE, "W-" + index, message, "/Invoice", "rules.sch",
                new ValidationIssueDetails("invoice.xml", "test", "warning"), "");
            if (index % 250 == 0) {
                report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-" + index, "short", "/Invoice", "ctc.sch",
                    new ValidationIssueDetails("invoice.xml", "test", "error"), "guidance " + index);
            }
        }

        WorkerProtocol.ResponseFile decoded = writeAndRead(WorkerProtocol.responseFromReports("oversized", report));
        List<ValidationIssue> issues = decoded.validationReport.issues();
        assertEquals(WorkerStatus.SUCCESS, decoded.status);
        assertEquals(List.of("BR-0", "BR-250", "BR-500", "BR-750"), issues.stream()
            .filter(issue -> issue.severity() == Severity.ERROR).map(ValidationIssue::code)
            .toList());
        ValidationIssue errorIssue = issues.stream()
            .filter(issue -> "BR-250".equals(issue.code())).findFirst().orElseThrow();
        assertEquals("guidance 250", decoded.validationReport.guidanceFor(errorIssue));
        assertEquals("error", decoded.validationReport.detailsFor(errorIssue).role());

        ValidationIssue notice = issues.get(issues.size() - 1);
        assertEquals(WorkerProtocol.TRIM_NOTICE_CODE, notice.code());
        assertEquals(Severity.WARNING, notice.severity());
        int shown = issues.size() - 1;
        assertTrue(shown > 4 && shown < 1_004, "only part of the report fits");
        assertTrue(notice.message().contains(shown + " of 1004 findings are shown"), notice.message());
        assertTrue(notice.message().contains("0 errors, " + (1_004 - shown) + " warnings"), notice.message());
        // Kept warnings stay in their original order.
        List<Integer> warningNumbers = issues.stream().filter(issue -> issue.code().startsWith("W-"))
            .map(issue -> Integer.parseInt(issue.code().substring(2))).toList();
        assertEquals(warningNumbers.stream().sorted().toList(), warningNumbers);
    }

    @Test
    void trimmedReportStillBlocksWhenBlockingFindingsAreOmitted() throws Exception {
        ValidationReport report = new ValidationReport();
        String message = "validation detail ".repeat(800);
        for (int index = 0; index < 1_000; index++) {
            report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-" + index, message, "/Invoice", "rules.sch",
                new ValidationIssueDetails("invoice.xml", "test", "error"), "");
        }
        report.add(Severity.FATAL, ValidationLayer.XML, "XML-FATAL", "not well formed", "", "");

        WorkerProtocol.ResponseFile decoded = writeAndRead(WorkerProtocol.responseFromReports("blocking", report));
        List<ValidationIssue> issues = decoded.validationReport.issues();
        assertTrue(issues.stream().anyMatch(issue -> "XML-FATAL".equals(issue.code())), "the fatal finding is kept");
        ValidationIssue notice = issues.get(issues.size() - 1);
        assertEquals(WorkerProtocol.TRIM_NOTICE_CODE, notice.code());
        assertEquals(Severity.ERROR, notice.severity());
        assertEquals(ValidationLayer.PHIVE, notice.layer());
        assertTrue(decoded.validationReport.hasBlockingErrors());
    }

    @Test
    void reportWithTooManyFindingsIsTrimmedToTheFindingLimit() throws Exception {
        ValidationReport report = new ValidationReport();
        for (int index = 0; index < WorkerProtocol.MAX_ISSUES + 500; index++) {
            report.add(Severity.INFO, ValidationLayer.PHIVE, "I-" + index, "note", "", "");
        }
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-LAST", "late error", "", "");

        WorkerProtocol.ResponseFile decoded = writeAndRead(WorkerProtocol.responseFromReports("many", report));
        List<ValidationIssue> issues = decoded.validationReport.issues();
        assertEquals(WorkerProtocol.MAX_ISSUES, issues.size());
        assertEquals("BR-LAST", issues.get(issues.size() - 2).code());
        assertEquals(WorkerProtocol.TRIM_NOTICE_CODE, issues.get(issues.size() - 1).code());
        assertEquals(Severity.INFO, issues.get(issues.size() - 1).severity());
    }

    @Test
    void reportWithinTheLimitsIsNotTrimmed() throws Exception {
        ValidationReport report = new ValidationReport();
        for (int index = 0; index < 100; index++) {
            report.add(Severity.WARNING, ValidationLayer.PHIVE, "W-" + index, "warning", "", "");
        }
        WorkerProtocol.ResponseFile decoded = writeAndRead(WorkerProtocol.responseFromReports("small", report));
        assertEquals(100, decoded.validationReport.issues().size());
        assertTrue(decoded.validationReport.issues().stream()
            .noneMatch(issue -> WorkerProtocol.TRIM_NOTICE_CODE.equals(issue.code())));
    }

    private static WorkerProtocol.ResponseFile writeAndRead(WorkerProtocol.ResponseFile response) throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerProtocol.writeResponse(job.path(), response);
            assertTrue(Files.size(job.path().resolve("response.json")) <= WorkerProtocol.MAX_RESPONSE_BYTES);
            return WorkerProtocol.readVerifiedResponse(job.path());
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void validatesAnonymizedFranceCtcRegressionFixtureAndPreservesFindingOrder() throws Exception {
        var resource = getClass().getResource("/samples/france-ctc-regression-anonymized-ubl.xml");
        assertNotNull(resource, "regression fixture is missing");
        Path fixture = Path.of(resource.toURI());
        byte[] input = Files.readAllBytes(fixture);
        String fixtureText = new String(input, StandardCharsets.UTF_8);
        assertTrue(fixtureText.contains("ANONYMIZED"));
        assertTrue(fixtureText.contains("sanitized-attachment.pdf"));

        String sourceName = fixture.getFileName().toString();
        ValidationReport expected = new FacturxService().validateXml(
            input, sourceName, ValidationProfile.FRANCE_CTC);
        // France CTC 1.4-04 no longer echoes the attachment payload; the long-finding
        // round trip is covered by the protocol test above.
        assertTrue(expected.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.FR_CTC),
            "fixture must retain France CTC findings");

        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML, new byte[0], null, sourceName, sourceName,
            ValidationProfile.FRANCE_CTC);
        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(2))) {
            result = client.execute(request, fixture);
        }

        assertEquals(WorkerStatus.SUCCESS, result.status(), result.message());
        assertEquals(expected.issues().size(), result.validationReport().issues().size());
        for (int index = 0; index < expected.issues().size(); index++) {
            var expectedIssue = expected.issues().get(index);
            var actualIssue = result.validationReport().issues().get(index);
            assertEquals(expectedIssue.severity(), actualIssue.severity());
            assertEquals(expectedIssue.layer(), actualIssue.layer());
            assertEquals(expectedIssue.code(), actualIssue.code());
            if (RuleSetVersions.CODE.equals(expectedIssue.code())) {
                // The worker lists only the versions its build packages; the test class path has them all.
                RuleSetVersions all = RuleSetVersions.of(new ValidationReport(List.of(expectedIssue))).orElseThrow();
                RuleSetVersions packaged = RuleSetVersions.of(new ValidationReport(List.of(actualIssue))).orElseThrow();
                assertEquals(all.usedVesId(), packaged.usedVesId());
                assertEquals(all.defaultVersion(), packaged.defaultVersion());
                assertTrue(all.versions().containsAll(packaged.versions()), packaged.versions().toString());
            } else {
                assertEquals(expectedIssue.message(), actualIssue.message());
            }
            assertEquals(expectedIssue.location(), actualIssue.location());
            assertEquals(expectedIssue.artefact(), actualIssue.artefact());
            assertEquals(expected.detailsFor(expectedIssue), result.validationReport().detailsFor(actualIssue));
            assertEquals(expected.guidanceFor(expectedIssue), result.validationReport().guidanceFor(actualIssue));
        }
    }

    @Test
    void validatesWithTheRuleSetVersionTheRequestNames() throws Exception {
        var resource = getClass().getResource("/samples/france-ctc-regression-anonymized-ubl.xml");
        assertNotNull(resource, "regression fixture is missing");
        Path fixture = Path.of(resource.toURI());
        String sourceName = fixture.getFileName().toString();

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(2))) {
            WorkerResult newest = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML, new byte[0],
                null, sourceName, sourceName, ValidationProfile.DEFAULT), fixture);
            assertEquals(WorkerStatus.SUCCESS, newest.status(), newest.message());
            RuleSetVersions versions = RuleSetVersions.of(newest.validationReport()).orElseThrow();
            assertTrue(versions.defaultUsed(), versions.toString());
            assertTrue(versions.versions().size() > 1, "an older version must stay selectable: " + versions);
            String older = versions.versions().get(versions.versions().indexOf(versions.defaultVersion()) + 1);

            WorkerResult chosen = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML, new byte[0],
                null, sourceName, sourceName, ValidationProfile.DEFAULT, older), fixture);
            assertEquals(WorkerStatus.SUCCESS, chosen.status(), chosen.message());
            RuleSetVersions used = RuleSetVersions.of(chosen.validationReport()).orElseThrow();
            assertEquals(older, used.usedVersion());
            assertEquals(versions.versions(), used.versions());
            // The older rules are in this build and ran.
            assertFalse(chosen.validationReport().issues().stream().anyMatch(issue ->
                issue.code().endsWith("PHIVE-ERROR") || issue.code().equals(RuleSetVersions.UNAVAILABLE_CODE)),
                chosen.validationReport().issues().toString());
        }
    }

    @Test
    void theRuleSetVersionTravelsInTheRequestFileOnlyWhenChosen() throws Exception {
        byte[] xml = "<invoice/>".getBytes(StandardCharsets.UTF_8);
        WorkerRequest newest = new WorkerRequest(WorkerOperation.VALIDATE_XML, xml, null,
            "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT);
        WorkerRequest older = new WorkerRequest(WorkerOperation.VALIDATE_XML, xml, null,
            "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT, " 2025.11 ");
        assertEquals("", newest.ruleSetVersion());
        assertEquals("2025.11", older.ruleSetVersion());
        assertThrows(IllegalArgumentException.class, () -> new WorkerRequest(WorkerOperation.VALIDATE_XML, xml,
            null, "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT, "1.0/../x"));

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerPaths.writePrivateFile(job.path(), "payload.xml", xml);
            WorkerProtocol.writeRequest(job.path(), "version-check", older, "payload.xml", null);
            assertEquals("2025.11", WorkerProtocol.readRequest(job.path()).ruleSetVersion);
            Files.delete(job.path().resolve("request.json"));
            WorkerProtocol.writeRequest(job.path(), "version-check-2", newest, "payload.xml", null);
            assertEquals("", WorkerProtocol.readRequest(job.path()).ruleSetVersion);
            assertFalse(Files.readString(job.path().resolve("request.json")).contains("ruleSetVersion"));
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void retainsLogicalExtensionsForPrimaryAndSupplementalPdfPaths() throws Exception {
        WorkerRequest xmlRequest = new WorkerRequest(
            WorkerOperation.VALIDATE_XML_FACTURX,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            new byte[] {'%', 'P', 'D', 'F'},
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        assertEquals("invoice.xml", InvoiceWorkerClient.payloadFileName(xmlRequest, true));

        WorkerRequest pdfRequest = new WorkerRequest(
            WorkerOperation.VALIDATE_PDF,
            new byte[] {'%', 'P', 'D', 'F'},
            null,
            null,
            "invoice.pdf",
            ValidationProfile.DEFAULT);
        assertEquals("invoice.pdf", pdfRequest.sourceName());
        assertEquals("invoice.pdf", InvoiceWorkerClient.payloadFileName(pdfRequest, false));

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerPaths.writePrivateFile(job.path(), "payload.xml", xmlRequest.input());
            WorkerPaths.writePrivateFile(job.path(), "source.pdf", xmlRequest.sourcePdf());
            WorkerProtocol.writeRequest(job.path(), "extension-check", xmlRequest,
                "payload.xml", InvoiceWorkerClient.SUPPLEMENTAL_PDF_FILE);
            WorkerProtocol.RequestFile decoded = WorkerProtocol.readRequest(job.path());
            assertEquals(InvoiceWorkerClient.SUPPLEMENTAL_PDF_FILE, decoded.sourcePdfFile);

            assertThrows(WorkerProtocolException.class, () ->
                WorkerProtocol.writeRequest(job.path(), "extension-check-2", xmlRequest,
                    "payload.xml", "source-pdf.bin"));
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void streamsPathBackedPayloadIntoPrivateJobWithoutChangingTheSource() throws Exception {
        Path source = temporaryDirectory.resolve("large-invoice.xml");
        byte[] xml = "<invoice>streamed</invoice>".getBytes(StandardCharsets.UTF_8);
        Files.write(source, xml);
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            new byte[0],
            null,
            source.getFileName().toString(),
            source.getFileName().toString(),
            ValidationProfile.DEFAULT);

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            WorkerResult result = client.execute(request, source);
            assertEquals(WorkerStatus.SUCCESS, result.status());
        }
        byte[] unchanged = Files.readAllBytes(source);
        assertEquals(xml[0], unchanged[0]);
        assertEquals(xml[xml.length - 1], unchanged[unchanged.length - 1]);
        assertJobRootEmpty("streamed worker job should be cleaned up");
    }

    @Test
    void enforcesXmlLimitBeforeParentCopiesAndBeforeWorkerParses() throws Exception {
        byte[] oversized = new byte[(int) WorkerProtocol.MAX_XML_BYTES + 1];
        assertThrows(IllegalArgumentException.class, () -> new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            oversized,
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT));

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerPaths.writePrivateFile(job.path(), "payload.xml", oversized);
            Files.writeString(job.path().resolve("request.json"), """
                {"protocolVersion":3,"requestId":"xml-limit","operation":"VALIDATE_XML",
                 "payloadFile":"payload.xml","sourceName":"invoice.xml","systemId":"invoice.xml",
                 "validationProfile":"DEFAULT"}
                """, StandardCharsets.UTF_8);
            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST,
                InvoiceWorkerMain.run(job.path()));
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("PAYLOAD_TOO_LARGE", response.errorCode);
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void visualizesXmlToSeparateVerifiedOutputFile() {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VISUALIZE_XML_TO_PDF,
            validInvoiceXml("WORKER-PDF").getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(90))) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.SUCCESS, result.status(), result.message());
        assertEquals(1, result.outputs().size());
        assertEquals("pdf", result.outputs().getFirst().kind());
        assertTrue(new String(result.outputs().getFirst().bytes(), 0, 4, StandardCharsets.US_ASCII)
            .equals("%PDF"));
    }

    @Test
    void anonymizesXmlAndBuildsAnAnonymizedFacturx() {
        byte[] input = validInvoiceXml("WORKER-ANONYMIZE").getBytes(StandardCharsets.UTF_8);
        WorkerResult xml;
        WorkerResult pdf;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(90))) {
            xml = client.execute(new WorkerRequest(WorkerOperation.ANONYMIZE_XML, input, null,
                "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT));
            pdf = client.execute(new WorkerRequest(WorkerOperation.ANONYMIZE_TO_FACTURX, input, null,
                "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT));
        }

        assertEquals(WorkerStatus.SUCCESS, xml.status(), xml.message());
        String anonymized = new String(WorkerResultAdapter.singleOutputBytes(xml, "xml"), StandardCharsets.UTF_8);
        assertFalse(anonymized.contains("WORKER-ANONYMIZE"), anonymized);
        assertTrue(anonymized.contains("CrossIndustryInvoice"), anonymized);
        assertEquals(WorkerStatus.SUCCESS, pdf.status(), pdf.message());
        assertEquals("%PDF", new String(WorkerResultAdapter.singleOutputBytes(pdf, "pdf"), 0, 4,
            StandardCharsets.US_ASCII));
    }

    @Test
    void convertsCiiToUblWithoutTouchingAUserTarget() throws Exception {
        byte[] input = validInvoiceXml("WORKER-CONVERT").getBytes(StandardCharsets.UTF_8);
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.CONVERT_CII_TO_UBL,
            input,
            null,
            "invoice.cii",
            "invoice.cii",
            ValidationProfile.DEFAULT);

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(90))) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.SUCCESS, result.status(), result.message());
        assertEquals(1, result.outputs().size());
        assertTrue(new String(result.outputs().getFirst().bytes(), StandardCharsets.UTF_8)
            .contains("Invoice"));
        assertFalse(Files.exists(temporaryDirectory.resolve("invoice.ubl.xml")));
    }

    @Test
    void makesAFacturxPdfFromATestInvoice() throws Exception {
        TestInvoice.Country france = TestInvoice.Country.FRANCE;
        byte[] ubl = new FacturxService().createTestInvoice(new TestInvoice(france, TestInvoice.Format.FACTURX_EN16931,
            TestInvoice.Process.S1, false, "WORKER-TEST", LocalDate.of(2026, 12, 8), null, null, france.sampleLines(),
            List.of()));

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(90))) {
            result = client.execute(new WorkerRequest(WorkerOperation.CONVERT_TO_FACTURX, ubl, null,
                "test-invoice.xml", "test-invoice.xml", ValidationProfile.DEFAULT));
        }

        assertEquals(WorkerStatus.SUCCESS, result.status(), result.message());
        Path pdf = temporaryDirectory.resolve("test-invoice.pdf");
        Files.write(pdf, WorkerResultAdapter.singleOutputBytes(result, "pdf"));
        assertTrue(new String(new FacturxService().extractPrimaryXml(pdf), StandardCharsets.UTF_8).contains("WORKER-TEST"));
    }

    @Test
    void makesAZugferdXRechnungPdfOrSaysWhichXRechnungRulesFail() throws Exception {
        TestInvoice.Country germany = TestInvoice.Country.GERMANY;
        byte[] ubl = new FacturxService().createTestInvoice(new TestInvoice(germany, TestInvoice.Format.PEPPOL_BIS,
            TestInvoice.Process.BILLING, false, "WORKER-XR", LocalDate.of(2026, 12, 8), null, null,
            germany.sampleLines(), List.of()));
        String withoutReference = new String(ubl, StandardCharsets.UTF_8)
            .replaceFirst("<cbc:BuyerReference>[^<]*</cbc:BuyerReference>", "");

        WorkerResult made;
        WorkerResult refused;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(90))) {
            made = client.execute(new WorkerRequest(WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG, ubl, null,
                "invoice.xml", "invoice.xml", ValidationProfile.DEFAULT));
            refused = client.execute(new WorkerRequest(WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG,
                withoutReference.getBytes(StandardCharsets.UTF_8), null, "invoice.xml", "invoice.xml",
                ValidationProfile.DEFAULT));
        }

        assertEquals(WorkerStatus.SUCCESS, made.status(), made.message());
        Path pdf = temporaryDirectory.resolve("invoice-xrechnung.pdf");
        Files.write(pdf, WorkerResultAdapter.singleOutputBytes(made, "pdf"));
        assertTrue(new String(new FacturxService().extractPrimaryXml(pdf), StandardCharsets.UTF_8)
            .contains("urn:xeinkauf.de:kosit:xrechnung_3.0"));
        assertTrue(refused.status() != WorkerStatus.SUCCESS, refused.message());
        assertTrue(refused.message().contains("does not meet XRechnung 3.0"), refused.message());
    }

    @Test
    void carriesTheValidationProfileThroughWorkerRequestRoundTrip() throws Exception {
        byte[] input = validInvoiceXml("WORKER-ROUNDTRIP").getBytes(StandardCharsets.UTF_8);
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            input,
            null,
            "invoice.xml",
            "invoice-system.xml",
            ValidationProfile.FRANCE_CTC);

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerPaths.writePrivateFile(job.path(), "payload.xml", input);
            WorkerProtocol.writeRequest(job.path(), "profile-roundtrip", request, "payload.xml", null);
            WorkerProtocol.RequestFile decoded = WorkerProtocol.readRequest(job.path());
            assertEquals(WorkerOperation.VALIDATE_XML, decoded.operation);
            assertEquals(ValidationProfile.FRANCE_CTC, decoded.validationProfile);
            assertEquals("invoice.xml", decoded.sourceName);
            assertEquals("invoice-system.xml", decoded.systemId);
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void rejectsInvalidValidationProfileAndObsoleteFieldsAtWorkerBoundary() throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            Files.writeString(job.path().resolve("request.json"), """
                {"protocolVersion":3,"requestId":"invalid-profile","operation":"VALIDATE_XML",
                 "payloadFile":"payload.xml","sourceName":"invoice.xml","systemId":"invoice.xml",
                 "validationProfile":"NO_SUCH_PROFILE"}
                """, StandardCharsets.UTF_8);
            Files.writeString(job.path().resolve("payload.xml"), validInvoiceXml("WORKER-INVALID-PROFILE"),
                StandardCharsets.UTF_8);

            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST, InvoiceWorkerMain.run(job.path()));
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("INVALID_ENUM", response.errorCode);
        } finally {
            WorkerPaths.cleanup(job);
        }

        job = WorkerPaths.createJob();
        try {
            Files.writeString(job.path().resolve("request.json"), """
                {"protocolVersion":3,"requestId":"obsolete-field","operation":"VALIDATE_XML",
                 "payloadFile":"payload.xml","sourceName":"invoice.xml","systemId":"invoice.xml",
                 "validationProfile":"DEFAULT","franceCtcF1Profile":"BASE"}
                """, StandardCharsets.UTF_8);
            Files.writeString(job.path().resolve("payload.xml"), validInvoiceXml("WORKER-OBSOLETE-FIELD"),
                StandardCharsets.UTF_8);

            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST, InvoiceWorkerMain.run(job.path()));
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("UNKNOWN_FIELD", response.errorCode);
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void rejectsLegacyWorkerProtocolVersionExplicitly() throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            Files.writeString(job.path().resolve("request.json"), """
                {"protocolVersion":2,"requestId":"legacy-protocol","operation":"VALIDATE_XML",
                 "payloadFile":"payload.xml","sourceName":"invoice.xml","systemId":"invoice.xml",
                 "validationProfile":"DEFAULT"}
                """, StandardCharsets.UTF_8);
            Files.writeString(job.path().resolve("payload.xml"), validInvoiceXml("WORKER-LEGACY"),
                StandardCharsets.UTF_8);

            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST, InvoiceWorkerMain.run(job.path()));
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("PROTOCOL_VERSION", response.errorCode);
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void rejectsDuplicateAndUnknownRequestFieldsBeforeOperation() throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            Files.writeString(job.path().resolve("request.json"), """
                {"protocolVersion":3,"requestId":"duplicate","requestId":"again",
                 "operation":"VALIDATE_XML","payloadFile":"payload.bin"}
                """, StandardCharsets.UTF_8);
            Files.write(job.path().resolve("payload.bin"), "<broken>".getBytes(StandardCharsets.UTF_8));
            int exit = InvoiceWorkerMain.run(job.path());
            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST, exit);
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("DUPLICATE_FIELD", response.errorCode);
        } finally {
            WorkerPaths.cleanup(job);
        }

        assertThrows(IllegalArgumentException.class,
            () -> WorkerPaths.requireSingleEntryName("../payload.bin", "payload"));
        assertThrows(IllegalArgumentException.class,
            () -> WorkerPaths.requireSingleEntryName("C:\\payload.bin", "payload"));
    }

    @Test
    void responseDigestTamperingIsRejected() throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerProtocol.writeResponse(job.path(), WorkerProtocol.responseFromReports(
                "integrity", new com.facturxutils.core.ValidationReport()));
            Path response = job.path().resolve("response.json");
            Files.writeString(response, Files.readString(response) + " ", StandardCharsets.UTF_8);
            assertThrows(Exception.class, () -> WorkerProtocol.readVerifiedResponse(job.path()));
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void preservesEveryValidationFieldAndFindingOrderThroughResponseCodec() throws Exception {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-FR-TEST",
            "validation message", "/rsm:Invoice", "fr-artefact.sch",
            new ValidationIssueDetails("invoice.xml", "exists(/rsm:Invoice)", "error"),
            "Use the expected value.");
        report.add(Severity.WARNING, ValidationLayer.XML, "XML-WARN",
            "second finding", "line 2", "", ValidationIssueDetails.EMPTY, "");

        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerProtocol.writeResponse(job.path(), WorkerProtocol.responseFromReports("fidelity", report));
            WorkerProtocol.ResponseFile decoded = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals(2, decoded.validationReport.issues().size());
            var first = decoded.validationReport.issues().getFirst();
            assertEquals(Severity.ERROR, first.severity());
            assertEquals(ValidationLayer.FR_CTC, first.layer());
            assertEquals("BR-FR-TEST", first.code());
            assertEquals("validation message", first.message());
            assertEquals("/rsm:Invoice", first.location());
            assertEquals("fr-artefact.sch", first.artefact());
            assertEquals(new ValidationIssueDetails("invoice.xml", "exists(/rsm:Invoice)", "error"),
                decoded.validationReport.detailsFor(first));
            assertEquals("Use the expected value.", decoded.validationReport.guidanceFor(first));
            assertEquals("XML-WARN", decoded.validationReport.issues().get(1).code());
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void rejectsNonPrivateJobDirectoryWhenPosixSecurityIsAvailable() throws Exception {
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            PosixFileAttributeView posix = Files.getFileAttributeView(
                job.path(), PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            Assumptions.assumeTrue(posix != null, "POSIX security view is unavailable");
            Files.setPosixFilePermissions(job.path(), Set.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ));
            assertThrows(WorkerProtocolException.class,
                () -> WorkerPaths.canonicalJobRoot(job.path()));
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void forwardsOnlyMinimalRuntimeEnvironment() {
        Map<String, String> environment = new java.util.HashMap<>(Map.of(
            "PATH", "runtime",
            "HOME", "home",
            "PEPPOLUTILS_NATIVE_DIR", "native-dir",
            "OPENAI_API_KEY", "do-not-forward",
            "GEMINI_API_KEY", "do-not-forward",
            "GITHUB_TOKEN", "do-not-forward",
            "GH_TOKEN", "do-not-forward",
            "NPM_TOKEN", "do-not-forward",
            "AWS_SESSION_TOKEN", "do-not-forward",
            "PEPPOLUTILS_TEST", "not-forwarded"));

        InvoiceWorkerClient.sanitizeEnvironment(environment);

        assertEquals("runtime", environment.get("PATH"));
        assertEquals("home", environment.get("HOME"));
        assertFalse(environment.containsKey("PEPPOLUTILS_NATIVE_DIR"));
        assertFalse(environment.containsKey("OPENAI_API_KEY"));
        assertFalse(environment.containsKey("GEMINI_API_KEY"));
        assertFalse(environment.containsKey("GITHUB_TOKEN"));
        assertFalse(environment.containsKey("GH_TOKEN"));
        assertFalse(environment.containsKey("NPM_TOKEN"));
        assertFalse(environment.containsKey("AWS_SESSION_TOKEN"));
        assertFalse(environment.containsKey("PEPPOLUTILS_TEST"));
    }

    @Test
    void separateClientsCanRunConcurrentJobs() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        try (InvoiceWorkerClient first = new InvoiceWorkerClient(Duration.ofSeconds(30));
             InvoiceWorkerClient second = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            var firstFuture = first.executeAsync(request);
            var secondFuture = second.executeAsync(request);
            assertEquals(WorkerStatus.SUCCESS, firstFuture.get(30, TimeUnit.SECONDS).status());
            assertEquals(WorkerStatus.SUCCESS, secondFuture.get(30, TimeUnit.SECONDS).status());
        }
    }

    @Test
    void timeoutKillsExplicitWorkerAndCleansOnlyAfterItIsDead() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerCommandStrategy sleeper = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerSleepMain.class.getName()));

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMillis(250), sleeper)) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.TIMEOUT, result.status());
        assertJobRootEmpty("a terminated worker job should be cleaned up");
    }

    @Test
    void explicitCancelReturnsCancelledAndLeavesNoLiveJob() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerCommandStrategy sleeper = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerSleepMain.class.getName()));

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30), sleeper)) {
            var future = client.executeAsync(request);
            client.cancel();
            WorkerResult result = future.get(10, TimeUnit.SECONDS);
            assertEquals(WorkerStatus.CANCELLED, result.status());
        }
        assertJobRootEmpty("a cancelled worker job should be cleaned up after process death");
    }

    @Test
    void anInterruptedCallerStillDeletesTheJobAndKeepsItsInterrupt() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerCommandStrategy sleeper = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerSleepMain.class.getName()));
        Path jobRoot = temporaryDirectory.resolve("worker-jobs");
        WorkerResult[] result = new WorkerResult[1];
        boolean[] interruptKept = new boolean[1];

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30), sleeper)) {
            Thread caller = Thread.ofPlatform().start(() -> {
                result[0] = client.execute(request);
                interruptKept[0] = Thread.currentThread().isInterrupted();
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!hasEntries(jobRoot) && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertTrue(hasEntries(jobRoot), "the worker job should have started");
            Thread.sleep(500); // past the request files, into the wait for the worker
            caller.interrupt();
            caller.join(TimeUnit.SECONDS.toMillis(10));
            assertFalse(caller.isAlive());
        }

        assertEquals(WorkerStatus.CANCELLED, result[0].status());
        assertTrue(interruptKept[0], "the caller's interrupt should be restored");
        assertJobRootEmpty("an interrupted worker call should still delete its job directory");
    }

    @Test
    void closeReturnsOnlyAfterTheActiveCallDeletedItsJob() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerCommandStrategy sleeper = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerSleepMain.class.getName()));
        Path jobRoot = temporaryDirectory.resolve("worker-jobs");
        InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30), sleeper);
        CompletableFuture<WorkerResult> future = client.executeAsync(request);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!hasEntries(jobRoot) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(hasEntries(jobRoot), "the worker job should have started");
        Thread.sleep(500); // past the request files, into the wait for the worker

        // The native window exits the process as soon as close() returns (Exit and cancel).
        client.close();
        assertJobRootEmpty("close() should return only after the active call deleted its job directory");
        assertEquals(WorkerStatus.CANCELLED, future.get(10, TimeUnit.SECONDS).status());
    }

    @Test
    void theStartUpSweepDeletesOnlyOldJobDirectories() throws Exception {
        Path jobRoot = temporaryDirectory.resolve("worker-jobs");
        assertEquals(0, WorkerPaths.sweepStaleJobs(WorkerPaths.STALE_JOB_AGE, Instant.now()));
        assertFalse(Files.exists(jobRoot), "the sweep should not create the jobs root");

        WorkerPaths.JobDirectory stale = WorkerPaths.createJob();
        Files.writeString(stale.path().resolve("invoice.xml"), "<invoice/>");
        WorkerPaths.JobDirectory fresh = WorkerPaths.createJob();
        Path other = Files.createDirectory(jobRoot.resolve("other"));
        Instant now = Instant.now();
        java.nio.file.attribute.FileTime old = java.nio.file.attribute.FileTime.from(now.minus(Duration.ofHours(2)));
        Files.setLastModifiedTime(stale.path(), old);
        Files.setLastModifiedTime(other, old);

        assertEquals(1, WorkerPaths.sweepStaleJobs(WorkerPaths.STALE_JOB_AGE, now));
        assertFalse(Files.exists(stale.path()), "a job directory older than the limit should be deleted");
        assertTrue(Files.isDirectory(fresh.path()), "a recent job directory may belong to a running worker");
        assertTrue(Files.isDirectory(other), "only job-* directories are swept");
    }

    private static boolean hasEntries(Path directory) throws Exception {
        if (!Files.isDirectory(directory)) {
            return false;
        }
        try (var entries = Files.list(directory)) {
            return entries.findAny().isPresent();
        }
    }

    @Test
    void workerRunsInItsJobDirectorySoRelativeWritesAreCleanedUp() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        Path marker = temporaryDirectory.resolve("working-directory.txt");
        WorkerCommandStrategy recorder = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerWorkingDirectoryMain.class.getName(),
            marker.toString()));

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30), recorder)) {
            client.execute(request);
        }

        Path workingDirectory = Path.of(Files.readString(marker));
        assertEquals(temporaryDirectory.resolve("worker-jobs").toRealPath(),
            workingDirectory.getParent().toRealPath());
        assertTrue(workingDirectory.getFileName().toString().startsWith("job-"), workingDirectory.toString());
        assertJobRootEmpty("a file the worker wrote to its working directory should be deleted with the job");
    }

    @Test
    void workerAnswersWithAFailureWhenTheOperationThrowsAnError() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VISUALIZE_XML_TO_PDF,
            "<invoice/>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerPaths.JobDirectory job = WorkerPaths.createJob();
        try {
            WorkerPaths.writePrivateFile(job.path(), "payload.xml", request.input());
            WorkerProtocol.writeRequest(job.path(), "worker-error", request, "payload.xml", null);

            int exitCode = InvoiceWorkerMain.run(job.path(), (root, decoded) -> {
                throw new LinkageError(WorkerCrashMain.SECRET + "\nsecond line");
            });

            assertEquals(InvoiceWorkerMain.EXIT_OPERATION_FAILURE, exitCode);
            WorkerProtocol.ResponseFile response = WorkerProtocol.readVerifiedResponse(job.path());
            assertEquals("worker-error", response.requestId);
            assertEquals(WorkerStatus.FAILED, response.status);
            assertEquals("INTERNAL_ERROR", response.errorCode);
            assertEquals("The worker stopped on an internal error: java.lang.LinkageError",
                response.message);
            assertFalse(response.message.contains(WorkerCrashMain.SECRET), response.message);
        } finally {
            WorkerPaths.cleanup(job);
        }
    }

    @Test
    void errorSummaryKeepsOnlyTheErrorClass() {
        assertEquals("java.lang.StackOverflowError",
            InvoiceWorkerMain.errorSummary(new StackOverflowError()));
        assertEquals("java.lang.LinkageError",
            InvoiceWorkerMain.errorSummary(new LinkageError(WorkerCrashMain.SECRET)));
        assertEquals("java.lang.AssertionError",
            InvoiceWorkerMain.errorSummary(new AssertionError(WorkerCrashMain.SECRET)));
    }

    @Test
    void workerThatExitsWithoutAResponseReportsItsExitCodeAndErrorClassOnly() throws Exception {
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.VALIDATE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8),
            null,
            "invoice.xml",
            "invoice.xml",
            ValidationProfile.DEFAULT);
        WorkerCommandStrategy crashing = new WorkerCommandStrategy(List.of(
            InvoiceWorkerClient.javaExecutable().toString(),
            "-cp", InvoiceWorkerClient.workerClasspath(), WorkerCrashMain.class.getName()));

        WorkerResult result;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30), crashing)) {
            result = client.execute(request);
        }

        assertEquals(WorkerStatus.FAILED, result.status());
        assertEquals("WORKER_EXITED", result.errorCode());
        assertEquals("The worker stopped without a result (exit code 1, java.lang.NoClassDefFoundError).",
            result.message());
        assertFalse(result.message().contains(WorkerCrashMain.SECRET), result.message());
        assertJobRootEmpty("a worker that died without a response should still have its job cleaned up");
    }

    @Test
    void workerExitedMessageKeepsOnlyAQualifiedThrowableName() {
        assertEquals("The worker stopped without a result (exit code 1).",
            InvoiceWorkerClient.workerExitedMessage(1, ""));
        assertEquals("The worker stopped without a result (exit code 1).",
            InvoiceWorkerClient.workerExitedMessage(1, "Exception in thread \"main\" with InvoiceError text"));
        assertEquals("The worker stopped without a result (exit code 1, "
                + "org.graalvm.nativeimage.MissingReflectionRegistrationError).",
            InvoiceWorkerClient.workerExitedMessage(1, "Exception in thread \"main\" "
                + "org.graalvm.nativeimage.MissingReflectionRegistrationError: Cannot reflectively access "
                + "java.lang.Long\n\tat org.apache.fop.fonts.FontCache.loadFrom(FontCache.java:1)"));
        assertEquals("The worker stopped without a result (exit code -1073741819, 0xC0000005).",
            InvoiceWorkerClient.workerExitedMessage(-1073741819, null));
    }

    @Test
    void workerClasspathEntriesAreAbsolute() {
        String separator = System.getProperty("path.separator");
        String classPath = InvoiceWorkerClient.absoluteClasspath("app.jar" + separator + "lib/*");

        for (String entry : classPath.split(Pattern.quote(separator))) {
            assertTrue(new File(entry).isAbsolute(), entry);
        }
        assertTrue(classPath.endsWith("*"), "a class-path wildcard must survive: " + classPath);
    }

    private void assertJobRootEmpty(String message) throws Exception {
        Path jobRoot = temporaryDirectory.resolve("worker-jobs");
        if (!Files.exists(jobRoot)) {
            return;
        }
        try (var entries = Files.list(jobRoot)) {
            assertTrue(entries.findAny().isEmpty(), message);
        }
    }

    static String validInvoiceXml(String invoiceId) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:factur-x.eu:1p0:en16931</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>%s</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime>
                  <udt:DateTimeString format="102">20260622</udt:DateTimeString>
                </ram:IssueDateTime>
              </rsm:ExchangedDocument>
              <rsm:SupplyChainTradeTransaction>
                <ram:IncludedSupplyChainTradeLineItem>
                  <ram:AssociatedDocumentLineDocument><ram:LineID>1</ram:LineID></ram:AssociatedDocumentLineDocument>
                  <ram:SpecifiedTradeProduct><ram:Name>Consulting service</ram:Name></ram:SpecifiedTradeProduct>
                  <ram:SpecifiedLineTradeAgreement>
                    <ram:GrossPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:GrossPriceProductTradePrice>
                    <ram:NetPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:NetPriceProductTradePrice>
                  </ram:SpecifiedLineTradeAgreement>
                  <ram:SpecifiedLineTradeDelivery><ram:BilledQuantity unitCode="C62">1</ram:BilledQuantity></ram:SpecifiedLineTradeDelivery>
                  <ram:SpecifiedLineTradeSettlement>
                    <ram:ApplicableTradeTax>
                      <ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>S</ram:CategoryCode>
                      <ram:RateApplicablePercent>20.00</ram:RateApplicablePercent>
                    </ram:ApplicableTradeTax>
                    <ram:SpecifiedTradeSettlementLineMonetarySummation><ram:LineTotalAmount>100.00</ram:LineTotalAmount></ram:SpecifiedTradeSettlementLineMonetarySummation>
                  </ram:SpecifiedLineTradeSettlement>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty><ram:Name>Seller</ram:Name></ram:SellerTradeParty>
                  <ram:BuyerTradeParty><ram:Name>Buyer</ram:Name></ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeDelivery/>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                    <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
                    <ram:GrandTotalAmount currencyID="EUR">120.00</ram:GrandTotalAmount>
                    <ram:DuePayableAmount currencyID="EUR">120.00</ram:DuePayableAmount>
                  </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                </ram:ApplicableHeaderTradeSettlement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """.formatted(invoiceId);
    }
}

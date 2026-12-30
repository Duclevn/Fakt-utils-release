package com.facturxutils.desktop.worker;

import com.facturxutils.core.CiiToUblResult;
import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryService;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolService;
import com.facturxutils.core.UblToCiiResult;
import com.facturxutils.core.ValidationReport;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Entry point for the one-shot worker JVM. No user target is ever opened here. */
public final class InvoiceWorkerMain {
    public static final int EXIT_SUCCESS = 0;
    public static final int EXIT_USAGE_OR_REQUEST = 2;
    public static final int EXIT_OPERATION_FAILURE = 3;

    private InvoiceWorkerMain() {
    }

    public static void main(String[] args) {
        NativeWorkerRuntime.prepare();
        // Exit explicitly: a library may leave a non-daemon thread behind,
        // and the one-shot worker must end as soon as its response is written.
        System.exit(run(args));
    }

    /** Run a job without terminating the current JVM; intended for focused tests. */
    public static int run(Path jobDirectory) {
        return run(jobDirectory, InvoiceWorkerMain::execute);
    }

    /** {@link #run(Path)} with a replaceable operation, so tests can make it fail. */
    static int run(Path jobDirectory, Operation operation) {
        Path root;
        try {
            root = WorkerPaths.canonicalJobRoot(jobDirectory);
        } catch (Exception exception) {
            return EXIT_USAGE_OR_REQUEST;
        }

        WorkerProtocol.RequestFile request = null;
        try {
            request = WorkerProtocol.readRequest(root);
            WorkerProtocol.ResponseFile response = operation.execute(root, request);
            WorkerProtocol.writeResponse(root, response);
            return response.status == WorkerStatus.SUCCESS ? EXIT_SUCCESS : EXIT_OPERATION_FAILURE;
        } catch (WorkerProtocolException exception) {
            writeFailure(root, request == null ? exception.requestId() : request.requestId,
                exception.errorCode(), exception.getMessage());
            return EXIT_USAGE_OR_REQUEST;
        } catch (Exception exception) {
            String message = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
            String code = exception instanceof com.facturxutils.core.FacturxException failure
                ? "CORE_" + failure.getCode().name() : "OPERATION_FAILED";
            writeFailure(root, request == null ? "" : request.requestId, code, message);
            return EXIT_OPERATION_FAILURE;
        } catch (Error error) {
            // A missing native-image registration, a stack overflow or a linkage
            // gap in a library must still answer the parent; otherwise the
            // desktop sees only a missing response.
            writeFailure(root, request == null ? "" : request.requestId, "INTERNAL_ERROR",
                "The worker stopped on an internal error: " + errorSummary(error));
            return EXIT_OPERATION_FAILURE;
        }
    }

    /** Only the error's class: a message can quote invoice content the user would then report. */
    static String errorSummary(Error error) {
        return error.getClass().getName();
    }

    /** One decoded request turned into a response; {@link #execute} outside tests. */
    @FunctionalInterface
    interface Operation {
        WorkerProtocol.ResponseFile execute(Path root, WorkerProtocol.RequestFile request) throws IOException;
    }

    /** Strict command line boundary: exactly {@code --job <owner-private-directory>}. */
    public static int run(String[] args) {
        if (args == null || args.length != 2 || !"--job".equals(args[0])
            || args[1] == null || args[1].isBlank()) {
            return EXIT_USAGE_OR_REQUEST;
        }
        return run(Path.of(args[1]));
    }

    private static WorkerProtocol.ResponseFile execute(Path root, WorkerProtocol.RequestFile request)
            throws IOException {
        Path payload = WorkerPaths.resolveRegularFile(root, request.payloadFile,
            payloadLimit(request.operation), "payloadFile");
        byte[] input = isPdfOperation(request.operation)
            ? new byte[0]
            : WorkerPaths.readRegularFileBytes(root, request.payloadFile,
                payloadLimit(request.operation), "payloadFile");
        Path sourcePdf = request.sourcePdfFile == null ? null
            : WorkerPaths.resolveRegularFile(root, request.sourcePdfFile,
                WorkerProtocol.MAX_SOURCE_BYTES, "sourcePdfFile");
        FacturxService service = new FacturxService(Locale.forLanguageTag(request.language));
        return switch (request.operation) {
            case INSPECT_PDF -> inspectPdf(root, request, payload, service);
            case VALIDATE_XML -> WorkerProtocol.responseFromReports(request.requestId,
                service.validateXml(input, request.systemId, request.validationProfile, request.ruleSetVersion));
            case VALIDATE_XML_FACTURX -> WorkerProtocol.responseFromReports(request.requestId,
                sourcePdf == null
                    ? service.validateXmlWithFacturxFormat(input, request.systemId, null,
                        request.validationProfile, request.ruleSetVersion)
                    : service.validateXmlWithFacturxFormat(input, request.systemId,
                        sourcePdf, request.validationProfile, request.ruleSetVersion));
            case VALIDATE_PDF -> WorkerProtocol.responseFromReports(request.requestId,
                service.validatePdf(payload, request.validationProfile, request.ruleSetVersion));
            case CONVERT_UBL_TO_CII -> convertUblToCii(root, request, payload, input, service);
            case CONVERT_CII_TO_UBL -> convertCiiToUbl(root, request, payload, input, service);
            case CONVERT_TO_FACTURX -> singleOutput(root, request, "pdf", "invoice-facturx.pdf", "pdf",
                service.convertToFacturx(input, root));
            case CONVERT_TO_ZUGFERD_XRECHNUNG -> singleOutput(root, request, "pdf", "invoice-xrechnung.pdf", "pdf",
                service.convertToZugferdXRechnung(input, root));
            case VISUALIZE_XML_TO_PDF -> visualize(root, request, input, service);
            case ANONYMIZE_XML -> singleOutput(root, request, "xml", "invoice-anonymized.xml", "xml",
                service.anonymizeXml(input));
            case ANONYMIZE_TO_FACTURX -> singleOutput(root, request, "pdf", "invoice-anonymized.pdf", "pdf",
                service.anonymizeToFacturx(input, root));
            case PEPPOL_LOOKUP -> peppolLookup(root, request, input);
            case PEPPOL_DIRECTORY_SEARCH -> directorySearch(root, request, input);
            case CHECK_FOR_UPDATES -> singleOutput(root, request, "txt", "newest-release.txt", "version",
                UpdateCheck.newestRelease().getBytes(StandardCharsets.US_ASCII));
        };
    }

    private static WorkerProtocol.ResponseFile inspectPdf(
        Path root,
        WorkerProtocol.RequestFile request,
        Path payload,
        FacturxService service) throws IOException {

        FacturxDocument document = service.openWithoutValidation(payload);
        Path xml = writeOutput(root, 0, "xml", document.originalXml());
        Path metadata = writeOutput(root, 1, "metadata",
            WorkerDocumentMetadata.encode(document.pdfPageCount(), document.summary()));
        return WorkerProtocol.responseFromOutputs(request.requestId, List.of(
            new WorkerProtocol.ProducedOutput("invoice.xml", "invoice-xml", xml,
                new ValidationReport()),
            new WorkerProtocol.ProducedOutput("invoice.metadata", "invoice-metadata", metadata,
                new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile convertUblToCii(
        Path root,
        WorkerProtocol.RequestFile request,
        Path payload,
        byte[] input,
        FacturxService service) throws IOException {

        UblToCiiResult result = service.convertUblToCiiContent(payload, input);
        Path output = writeOutput(root, 0, "xml", result.xml());
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput(fileName(result.suggestedOutputPath(), "invoice-cii.xml"),
                "xml", output, new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile convertCiiToUbl(
        Path root,
        WorkerProtocol.RequestFile request,
        Path payload,
        byte[] input,
        FacturxService service) throws IOException {

        CiiToUblResult result = service.convertCiiToUblContent(payload, input);
        Path output = writeOutput(root, 0, "xml", result.xml());
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput(fileName(result.suggestedOutputPath(), "invoice-ubl.xml"),
                "xml", output, new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile visualize(
        Path root,
        WorkerProtocol.RequestFile request,
        byte[] input,
        FacturxService service) throws IOException {

        Path output = writeOutput(root, 0, "pdf", service.visualizeXmlIntoPdf(input));
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput("invoice-visualization.pdf", "pdf", output,
                new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile singleOutput(
        Path root,
        WorkerProtocol.RequestFile request,
        String extension,
        String name,
        String kind,
        byte[] bytes) throws IOException {

        Path output = writeOutput(root, 0, extension, bytes);
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput(name, kind, output, new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile peppolLookup(
        Path root,
        WorkerProtocol.RequestFile request,
        byte[] input) throws IOException {

        List<WorkerPeppolLookups.Lookup> lookups = WorkerPeppolLookups.decodeRequest(input);
        List<PeppolLookupResult> results;
        try {
            results = WorkerPeppolLookups.run(lookups, new PeppolService()::lookup,
                WorkerPeppolLookups.LOOKUP_TIMEOUT);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Peppol lookups were interrupted.", exception);
        }
        Path output = writeOutput(root, 0, "bin", WorkerPeppolLookups.encodeResults(results));
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput("peppol-results.bin", "peppol-results", output,
                new ValidationReport())));
    }

    private static WorkerProtocol.ResponseFile directorySearch(
        Path root,
        WorkerProtocol.RequestFile request,
        byte[] input) throws IOException {

        List<WorkerDirectorySearches.Search> searches = WorkerDirectorySearches.decodeRequest(input);
        List<PeppolDirectorySearchResult> results;
        try {
            results = WorkerDirectorySearches.run(searches, new PeppolDirectoryService()::search,
                WorkerDirectorySearches.SEARCH_TIMEOUT);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Peppol Directory searches were interrupted.", exception);
        }
        Path output = writeOutput(root, 0, "bin", WorkerDirectorySearches.encodeResults(results));
        return WorkerProtocol.responseFromOutputs(request.requestId,
            List.of(new WorkerProtocol.ProducedOutput("peppol-directory-results.bin", "peppol-directory-results",
                output, new ValidationReport())));
    }

    private static Path writeOutput(Path root, int index, String extension, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length > WorkerProtocol.MAX_OUTPUT_BYTES) {
            throw new IOException("Worker output is empty or exceeds the output limit.");
        }
        String fileName = String.format("output-%04d.%s", index, extension);
        Path target = WorkerPaths.outputPath(root, fileName);
        Path temporary = WorkerPaths.outputPath(root, "." + fileName + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary)) {
            output.write(bytes);
            output.flush();
        }
        WorkerPaths.moveAtomically(temporary, target);
        return target;
    }

    private static long payloadLimit(WorkerOperation operation) {
        return isPdfOperation(operation)
            ? WorkerProtocol.MAX_SOURCE_BYTES
            : WorkerProtocol.MAX_XML_BYTES;
    }

    private static boolean isPdfOperation(WorkerOperation operation) {
        return operation == WorkerOperation.INSPECT_PDF
            || operation == WorkerOperation.VALIDATE_PDF;
    }

    private static String fileName(Path suggested, String fallback) {
        if (suggested == null || suggested.getFileName() == null
            || suggested.getFileName().toString().isBlank()) {
            return fallback;
        }
        String name = suggested.getFileName().toString();
        try {
            WorkerPaths.requireSingleEntryName(name, "suggested output name");
            return name;
        } catch (IllegalArgumentException exception) {
            return fallback;
        }
    }

    private static void writeFailure(Path root, String requestId, String code, String message) {
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        try {
            WorkerProtocol.writeResponse(root, WorkerProtocol.errorResponse(requestId, code, message));
        } catch (Exception ignored) {
            // The parent treats a missing response as a crashed worker. Never
            // print payloads or exception chains to stdout.
            System.err.println("worker response could not be written");
        }
    }
}

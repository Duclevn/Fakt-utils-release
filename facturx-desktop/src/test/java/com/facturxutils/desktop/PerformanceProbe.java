package com.facturxutils.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.core.XmlInvoiceAnalysis;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Test-scope operation probe used by tools/performance/run-performance.ps1. */
public final class PerformanceProbe {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PerformanceProbe() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = options(args);
        String command = options.getOrDefault("command", "");
        if ("prepare".equals(command)) {
            emitPrepared(PerformanceFixtureFactory.create(Path.of(required(options, "fixture-root"))));
            return;
        }
        if (!"probe".equals(command)) {
            emitError("invalid-command");
            return;
        }

        try {
            PerformanceFixtureFactory.FixtureSet fixtures = PerformanceFixtureFactory.load(
                Path.of(required(options, "fixture-root")));
            String scenario = options.getOrDefault("scenario", "");
            if ("worker-lifecycle".equals(scenario)) {
                emitWorkerProbe(fixtures);
            } else {
                emitProbe(scenario, fixtures);
            }
        } catch (ClassNotFoundException | NoClassDefFoundError missingWorkerApi) {
            emitDeferred("worker-api-unavailable");
        } catch (Throwable failure) {
            emitError(failure.getClass().getSimpleName());
            System.exit(2);
        }
    }

    private static void emitPrepared(PerformanceFixtureFactory.FixtureSet fixtures) throws Exception {
        ObjectNode result = base("prepare", fixtures);
        result.put("status", "ok");
        result.put("fixtureDigest", fixtures.fixtureDigest());
        result.put("correctnessToken", fixtures.correctnessToken());
        result.putObject("sizes")
            .put("ciiBytes", Files.size(fixtures.cii()))
            .put("ublBytes", Files.size(fixtures.ubl()))
            .put("pdfBytes", Files.size(fixtures.pdf()));
        System.out.println(MAPPER.writeValueAsString(result));
    }

    private static void emitProbe(String scenario, PerformanceFixtureFactory.FixtureSet fixtures)
        throws Exception {
        ObjectNode result = base(scenario, fixtures);
        MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
        ClassLoadingMXBean classes = ManagementFactory.getClassLoadingMXBean();
        long heapBefore = usedHeap(memory);
        long classesBefore = classes.getLoadedClassCount();
        long start = System.nanoTime();
        ObjectNode details = result.putObject("details");
        String correctness;
        switch (scenario) {
            case "service-construction" -> {
                new FacturxService();
                correctness = digest("service-construction\n" + PerformanceFixtureFactory.TOKEN);
            }
            case "xml-analysis-cii" -> {
                FacturxService service = new FacturxService();
                XmlInvoiceAnalysis analysis = service.analyzeXml(Files.readAllBytes(fixtures.cii()));
                correctness = digest(summaryKey(analysis.summary()) + "|cii=" + analysis.cii());
                details.put("syntax", "cii");
                details.put("endpointCount", analysis.peppolEndpoints().size());
                details.put("hasPeppolDocumentType", !analysis.peppolDocumentType().isBlank());
            }
            case "xml-analysis-ubl" -> {
                FacturxService service = new FacturxService();
                XmlInvoiceAnalysis analysis = service.analyzeXml(Files.readAllBytes(fixtures.ubl()));
                correctness = digest(summaryKey(analysis.summary()) + "|ubl=" + analysis.ubl());
                details.put("syntax", "ubl");
                details.put("endpointCount", analysis.peppolEndpoints().size());
                details.put("hasPeppolDocumentType", !analysis.peppolDocumentType().isBlank());
            }
            case "xml-validation" -> {
                FacturxService service = new FacturxService();
                ValidationReport report = service.validateXml(
                    Files.readAllBytes(fixtures.cii()), "synthetic-performance.xml");
                correctness = digest(validationKey(report));
                details.put("issueCount", report.issues().size());
                details.put("fatalCount", report.fatalCount());
                details.put("errorCount", report.errorCount());
                details.put("warningCount", report.warningCount());
            }
            case "visualize-en16931-2026" -> {
                // UBL 2.5 is read by reflection: shrinking its classes breaks only this path.
                String ubl = Files.readString(fixtures.ubl())
                    .replace("urn:cen.eu:en16931:2017", "urn:cen.eu:en16931:2026");
                byte[] pdf = new FacturxService().visualizeXmlIntoPdf(ubl.getBytes(StandardCharsets.UTF_8));
                correctness = "rendered";
                details.put("pdfBytes", pdf.length);
            }
            case "pdf-open" -> {
                FacturxService service = new FacturxService();
                FacturxDocument document = service.openWithoutValidation(fixtures.pdf());
                correctness = digest(summaryKey(document.summary()) + "|pages=" + document.pdfPageCount());
                details.put("pageCount", document.pdfPageCount());
                details.put("hasEmbeddedXml", document.originalXml() != null
                    && document.originalXml().length > 0);
            }
            default -> throw new IllegalArgumentException("Unknown performance scenario.");
        }
        long elapsedNanos = System.nanoTime() - start;
        long heapAfter = usedHeap(memory);
        long classesAfter = classes.getLoadedClassCount();
        result.put("status", "ok");
        result.put("elapsedMs", nanosToMillis(elapsedNanos));
        result.put("heapUsedBeforeBytes", heapBefore);
        result.put("heapUsedAfterBytes", heapAfter);
        result.put("classCountBefore", classesBefore);
        result.put("classCountAfter", classesAfter);
        result.put("classDelta", classesAfter - classesBefore);
        result.put("correctnessToken", correctness);
        System.out.println(MAPPER.writeValueAsString(result));
    }

    private static void emitWorkerProbe(PerformanceFixtureFactory.FixtureSet fixtures)
        throws Exception {
        ObjectNode result = base("worker-lifecycle", fixtures);
        long start = System.nanoTime();
        ObjectNode details = result.putObject("details");
        Class<?> clientClass = Class.forName("com.facturxutils.desktop.worker.InvoiceWorkerClient");
        Class<?> requestClass = Class.forName("com.facturxutils.desktop.worker.WorkerRequest");
        Class<?> operationClass = Class.forName("com.facturxutils.desktop.worker.WorkerOperation");
        Constructor<?> clientConstructor = clientClass.getConstructor(Duration.class);
        Constructor<?> requestConstructor = findWorkerRequestConstructor(requestClass);
        Method executeAsync = clientClass.getMethod("executeAsync", requestClass);
        Method close = clientClass.getMethod("close");
        Method statusMethod = null;
        Method outputsMethod = null;
        List<String> operationTokens = new ArrayList<>();
        Object client = clientConstructor.newInstance(Duration.ofSeconds(90));
        try {
            for (String operationName : List.of("VALIDATE_XML", "VISUALIZE_XML_TO_PDF")) {
                Object operation = Enum.valueOf(
                    operationClass.asSubclass(Enum.class), operationName);
                byte[] input = Files.readAllBytes(fixtures.cii());
                Object request = requestConstructor.newInstance(
                    operation, input, null,
                    "synthetic-performance.xml", "synthetic-performance.xml", null, null);
                CompletableFuture<?> future = (CompletableFuture<?>)executeAsync.invoke(client, request);
                Object workerResult = future.get();
                if (statusMethod == null) {
                    statusMethod = workerResult.getClass().getMethod("status");
                    outputsMethod = workerResult.getClass().getMethod("outputs");
                }
                String status = String.valueOf(statusMethod.invoke(workerResult));
                List<?> outputs = (List<?>)outputsMethod.invoke(workerResult);
                operationTokens.add(operationName + ':' + status + ':' + outputs.size());
                details.put(operationName.toLowerCase(Locale.ROOT) + "Status", status);
                details.put(operationName.toLowerCase(Locale.ROOT) + "OutputCount", outputs.size());
            }
        } finally {
            close.invoke(client);
        }
        details.put("functionalFailure", operationTokens.stream().anyMatch(value -> value.contains(":FAILED:")));
        details.put("operationCount", operationTokens.size());
        details.put("operationDigest", digest(String.join("|", operationTokens)));
        result.put("status", "ok");
        result.put("elapsedMs", nanosToMillis(System.nanoTime() - start));
        result.put("correctnessToken", digest(String.join("|", operationTokens)));
        System.out.println(MAPPER.writeValueAsString(result));
    }

    private static Constructor<?> findWorkerRequestConstructor(Class<?> requestClass) {
        for (Constructor<?> constructor : requestClass.getConstructors()) {
            if (constructor.getParameterCount() == 7) {
                return constructor;
            }
        }
        throw new IllegalStateException("WorkerRequest constructor is unavailable.");
    }

    private static void emitDeferred(String reason) throws Exception {
        ObjectNode result = MAPPER.createObjectNode();
        result.put("schemaVersion", 1);
        result.put("probe", "peppol-utils-performance");
        result.put("status", "deferred");
        result.put("reason", reason);
        System.out.println(MAPPER.writeValueAsString(result));
    }

    private static ObjectNode base(String scenario, PerformanceFixtureFactory.FixtureSet fixtures) {
        ObjectNode result = MAPPER.createObjectNode();
        result.put("schemaVersion", 1);
        result.put("probe", "peppol-utils-performance");
        result.put("scenario", scenario);
        result.put("fixtureDigest", fixtures.fixtureDigest());
        return result;
    }

    private static void emitError(String errorClass) throws Exception {
        ObjectNode result = MAPPER.createObjectNode();
        result.put("schemaVersion", 1);
        result.put("probe", "peppol-utils-performance");
        result.put("status", "error");
        result.put("errorClass", errorClass);
        System.out.println(MAPPER.writeValueAsString(result));
    }

    private static long usedHeap(MemoryMXBean memory) {
        MemoryUsage usage = memory.getHeapMemoryUsage();
        return usage == null ? -1 : usage.getUsed();
    }

    private static double nanosToMillis(long nanos) {
        return Math.round(nanos / 1_000_000.0 * 100.0) / 100.0;
    }

    private static String summaryKey(InvoiceSummary summary) {
        return String.join("|", List.of(
            summary.invoiceId(), summary.typeCode(), summary.issueDate(), summary.sellerName(),
            summary.buyerName(), summary.currency(), Integer.toString(summary.lineCount()),
            summary.guidelineId(), summary.syntaxId(), summary.profileName(), summary.vesId()));
    }

    private static String validationKey(ValidationReport report) {
        List<String> issues = new ArrayList<>();
        for (ValidationIssue issue : report.issues()) {
            issues.add(issue.severity().name() + ":" + issue.layer().name() + ":" + issue.code());
        }
        issues.sort(Comparator.naturalOrder());
        return String.join("|", issues);
    }

    private static String digest(String value) {
        try {
            return PerformanceFixtureFactory.sha256(value.getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException exception) {
            throw exception;
        }
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing option: " + key);
        }
        return value;
    }

    private static Map<String, String> options(String[] args) {
        java.util.LinkedHashMap<String, String> result = new java.util.LinkedHashMap<>();
        for (int index = 0; index < args.length; index++) {
            String argument = args[index];
            if (!argument.startsWith("--") || index + 1 >= args.length) {
                throw new IllegalArgumentException("Arguments must use --name value pairs.");
            }
            result.put(argument.substring(2).toLowerCase(Locale.ROOT), args[++index]);
        }
        return result;
    }
}

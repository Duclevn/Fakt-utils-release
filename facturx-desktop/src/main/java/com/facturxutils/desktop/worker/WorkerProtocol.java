package com.facturxutils.desktop.worker;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Streaming JSON codec and response integrity boundary for worker jobs. */
final class WorkerProtocol {
    static final int PROTOCOL_VERSION = 3;
    static final long MAX_SOURCE_BYTES = 100L * 1024L * 1024L;
    static final long MAX_XML_BYTES = 10L * 1024L * 1024L;
    static final long MAX_OUTPUT_BYTES = 100L * 1024L * 1024L;
    static final long MAX_TOTAL_OUTPUT_BYTES = 100L * 1024L * 1024L;
    static final long MAX_REQUEST_BYTES = 256L * 1024L;
    static final long MAX_RESPONSE_BYTES = 8L * 1024L * 1024L;
    /** Validation text may be large, but the authenticated response remains bounded. */
    static final int MAX_VALIDATION_TEXT_LENGTH = (int) MAX_RESPONSE_BYTES;
    static final int MAX_STRING_LENGTH = 16_384;
    static final int MAX_SYSTEM_ID_LENGTH = 4_096;
    static final int MAX_ISSUES = 20_000;
    static final int MAX_OUTPUTS = 256;
    /** Code of the notice that ends a report trimmed to fit the response. */
    static final String TRIM_NOTICE_CODE = "WORKER-REPORT-TRIMMED";
    private static final long TRIM_NOTICE_RESERVE_BYTES = 4_096;

    private static final String REQUEST_FILE = "request.json";
    private static final String RESPONSE_FILE = "response.json";
    private static final String RESPONSE_META_FILE = "response.meta";
    private static final JsonFactory JSON = JsonFactory.builder().build();
    private static final HexFormat HEX = HexFormat.of();

    private WorkerProtocol() {
    }

    static final class RequestFile {
        final String requestId;
        final WorkerOperation operation;
        final String payloadFile;
        final String sourcePdfFile;
        final String sourceName;
        final String systemId;
        final ValidationProfile validationProfile;
        /** The rule-set version to run instead of the newest; empty for the newest. */
        final String ruleSetVersion;
        /** The language of the pages the operation draws; empty for English. */
        final String language;

        RequestFile(String requestId, WorkerOperation operation, String payloadFile,
                    String sourcePdfFile, String sourceName, String systemId,
                    ValidationProfile validationProfile, String ruleSetVersion, String language) {
            this.requestId = requestId;
            this.operation = operation;
            this.payloadFile = payloadFile;
            this.sourcePdfFile = sourcePdfFile;
            this.sourceName = sourceName;
            this.systemId = systemId;
            this.validationProfile = validationProfile;
            this.ruleSetVersion = ruleSetVersion == null ? "" : ruleSetVersion;
            this.language = language == null ? "" : language;
        }
    }

    static final class OutputMetadata {
        final String file;
        final String name;
        final String kind;
        final long size;
        final String sha256;
        final ValidationReport validationReport;

        OutputMetadata(String file, String name, String kind, long size, String sha256,
                       ValidationReport validationReport) {
            this.file = file;
            this.name = name;
            this.kind = kind;
            this.size = size;
            this.sha256 = sha256;
            this.validationReport = validationReport == null ? new ValidationReport() : validationReport;
        }
    }

    static final class ResponseFile {
        final String requestId;
        final WorkerStatus status;
        final String errorCode;
        final String message;
        final ValidationReport validationReport;
        final List<OutputMetadata> outputs;

        ResponseFile(String requestId, WorkerStatus status, String errorCode, String message,
                     ValidationReport validationReport, List<OutputMetadata> outputs) {
            this.requestId = requestId == null ? "" : requestId;
            this.status = status == null ? WorkerStatus.FAILED : status;
            this.errorCode = errorCode == null ? "" : errorCode;
            this.message = message == null ? "" : message;
            this.validationReport = validationReport == null ? new ValidationReport() : validationReport;
            this.outputs = outputs == null ? List.of() : List.copyOf(outputs);
        }
    }

    record ProducedOutput(
        String name,
        String kind,
        Path path,
        ValidationReport validationReport
    ) {
        ProducedOutput {
            name = name == null || name.isBlank() ? path.getFileName().toString() : name;
            kind = kind == null || kind.isBlank() ? "binary" : kind;
            validationReport = validationReport == null ? new ValidationReport() : validationReport;
        }
    }

    static Path requestPath(Path root) throws IOException {
        return WorkerPaths.resolveRegularFile(root, REQUEST_FILE, MAX_REQUEST_BYTES, "request");
    }

    static RequestFile readRequest(Path root) throws IOException {
        Path requestPath = requestPath(root);
        try (InputStream raw = Files.newInputStream(requestPath);
             InputStream bounded = new BoundedInputStream(raw, MAX_REQUEST_BYTES);
             JsonParser parser = JSON.createParser(bounded)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new WorkerProtocolException("MALFORMED_REQUEST", "Worker request must be a JSON object.");
            }
            String requestId = "";
            Integer protocolVersion = null;
            WorkerOperation operation = null;
            String payloadFile = null;
            String sourcePdfFile = null;
            String sourceName = "invoice.xml";
            String systemId = "";
            ValidationProfile validationProfile = ValidationProfile.DEFAULT;
            String ruleSetVersion = "";
            String language = "";
            Set<String> fields = new HashSet<>();

            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new WorkerProtocolException("MALFORMED_REQUEST", "Worker request field is malformed.", requestId);
                }
                String field = parser.currentName();
                if (!fields.add(field)) {
                    throw new WorkerProtocolException("DUPLICATE_FIELD", "Duplicate request field: " + field, requestId);
                }
                JsonToken valueToken = parser.nextToken();
                try {
                    switch (field) {
                        case "protocolVersion" -> protocolVersion = readInt(parser, valueToken, field);
                        case "requestId" -> requestId = readString(parser, valueToken, field, 128);
                        case "operation" -> operation = parseEnum(readString(parser, valueToken, field, 128),
                            WorkerOperation.class, field);
                        case "payloadFile" -> payloadFile = readString(parser, valueToken, field, 255);
                        case "sourcePdfFile" -> sourcePdfFile = readOptionalString(parser, valueToken, field, 255);
                        case "sourceName" -> sourceName = readString(parser, valueToken, field, 255);
                        case "systemId" -> systemId = readString(parser, valueToken, field, MAX_SYSTEM_ID_LENGTH);
                        case "validationProfile" -> validationProfile = parseEnum(
                            readString(parser, valueToken, field, 128), ValidationProfile.class, field);
                        case "ruleSetVersion" -> ruleSetVersion = readString(parser, valueToken, field, 64);
                        case "language" -> language = readString(parser, valueToken, field, 2);
                        default -> throw new WorkerProtocolException("UNKNOWN_FIELD", "Unknown request field: " + field, requestId);
                    }
                } catch (WorkerProtocolException exception) {
                    throw new WorkerProtocolException(exception.errorCode(), exception.getMessage(), requestId, exception);
                }
            }
            if (parser.nextToken() != null) {
                throw new WorkerProtocolException("TRAILING_JSON", "Worker request contains trailing JSON.", requestId);
            }
            if (protocolVersion == null || protocolVersion != PROTOCOL_VERSION) {
                throw new WorkerProtocolException("PROTOCOL_VERSION", "Unsupported worker protocol version.", requestId);
            }
            requireRequestId(requestId);
            if (operation == null) {
                throw new WorkerProtocolException("MISSING_FIELD", "Request operation is required.", requestId);
            }
            if (payloadFile == null) {
                throw new WorkerProtocolException("MISSING_FIELD", "Request payloadFile is required.", requestId);
            }
            WorkerPaths.requireSingleEntryName(payloadFile, "payloadFile");
            if (sourcePdfFile != null) {
                WorkerPaths.requireSingleEntryName(sourcePdfFile, "sourcePdfFile");
                if (operation == WorkerOperation.VALIDATE_XML_FACTURX
                    && !sourcePdfFile.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                    throw new WorkerProtocolException("INVALID_PATH",
                        "sourcePdfFile must retain the .pdf extension.", requestId);
                }
            }
            WorkerPaths.requireSingleEntryName(sourceName, "sourceName");
            try {
                WorkerRequest.requireRuleSetVersion(ruleSetVersion);
                WorkerRequest.requireLanguage(language);
            } catch (IllegalArgumentException exception) {
                throw new WorkerProtocolException("MALFORMED_REQUEST", "Request " + exception.getMessage() + ".",
                    requestId, exception);
            }
            return new RequestFile(requestId, operation, payloadFile, sourcePdfFile,
                sourceName, systemId.isBlank() ? sourceName : systemId,
                validationProfile, ruleSetVersion, language);
        } catch (WorkerProtocolException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new WorkerProtocolException("MALFORMED_REQUEST", "Could not parse worker request.", "", exception);
        }
    }

    static void writeRequest(Path root, String requestId, WorkerRequest request,
                             String payloadFile, String sourcePdfFile) throws IOException {
        WorkerPaths.requireSingleEntryName(payloadFile, "payloadFile");
        if (sourcePdfFile != null) {
            WorkerPaths.requireSingleEntryName(sourcePdfFile, "sourcePdfFile");
            if (request.operation() == WorkerOperation.VALIDATE_XML_FACTURX
                && !sourcePdfFile.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                throw new WorkerProtocolException("INVALID_PATH",
                    "sourcePdfFile must retain the .pdf extension.");
            }
        }
        WorkerPaths.requireSingleEntryName(request.sourceName(), "sourceName");
        Path temporary = WorkerPaths.outputPath(root, ".request.json.tmp-" + UUID.randomUUID());
        Path target = WorkerPaths.outputPath(root, REQUEST_FILE);
        try (OutputStream output = Files.newOutputStream(temporary);
             JsonGenerator generator = JSON.createGenerator(output)) {
            generator.writeStartObject();
            generator.writeNumberField("protocolVersion", PROTOCOL_VERSION);
            generator.writeStringField("requestId", requestId);
            generator.writeStringField("operation", request.operation().name());
            generator.writeStringField("payloadFile", payloadFile);
            if (sourcePdfFile != null) {
                generator.writeStringField("sourcePdfFile", sourcePdfFile);
            }
            generator.writeStringField("sourceName", request.sourceName());
            generator.writeStringField("systemId", request.systemId());
            generator.writeStringField("validationProfile", request.validationProfile().name());
            if (!request.ruleSetVersion().isEmpty()) {
                generator.writeStringField("ruleSetVersion", request.ruleSetVersion());
            }
            if (!request.language().isEmpty()) {
                generator.writeStringField("language", request.language());
            }
            generator.writeEndObject();
            generator.flush();
        }
        WorkerPaths.moveAtomically(temporary, target);
    }

    static void writeResponse(Path root, ResponseFile response) throws IOException {
        Path target = WorkerPaths.outputPath(root, RESPONSE_FILE);
        Path temporary = writeResponseTemporary(root, response);
        if (Files.size(temporary) > MAX_RESPONSE_BYTES || exceedsIssueLimit(response)) {
            Files.deleteIfExists(temporary);
            temporary = writeResponseTemporary(root, trimmedResponse(response));
            // Check the size before the response takes its final name, so that a response that
            // cannot be trimmed still leaves room for the short failure response written instead.
            if (Files.size(temporary) > MAX_RESPONSE_BYTES) {
                Files.deleteIfExists(temporary);
                throw new IOException("Worker response exceeds the response limit.");
            }
        }
        WorkerPaths.moveAtomically(temporary, target);
        byte[] responseBytes = Files.readAllBytes(target);
        writeResponseMetadata(root, response.requestId, responseBytes);
    }

    private static Path writeResponseTemporary(Path root, ResponseFile response) throws IOException {
        Path temporary = WorkerPaths.outputPath(root, ".response.json.tmp-" + UUID.randomUUID());
        try (OutputStream output = Files.newOutputStream(temporary);
             JsonGenerator generator = JSON.createGenerator(output)) {
            writeResponseJson(generator, response);
            generator.flush();
        }
        return temporary;
    }

    private static boolean exceedsIssueLimit(ResponseFile response) {
        if (response.validationReport.issues().size() > MAX_ISSUES) {
            return true;
        }
        return response.outputs.stream().anyMatch(output -> output.validationReport.issues().size() > MAX_ISSUES);
    }

    /**
     * Returns the response with as many findings as fit within the response and finding limits,
     * most severe first. Each trimmed report keeps its findings in their original order and ends
     * with a notice that counts the omitted findings; the notice takes the highest omitted
     * severity, so a report that omits a blocking finding still blocks a strict save.
     */
    static ResponseFile trimmedResponse(ResponseFile response) throws IOException {
        List<ValidationReport> reports = new ArrayList<>();
        reports.add(response.validationReport);
        response.outputs.forEach(output -> reports.add(output.validationReport));
        List<List<ValidationIssue>> issues = reports.stream().map(ValidationReport::issues).toList();

        List<ValidationReport> empty = reports.stream().map(report -> new ValidationReport()).toList();
        long budget = MAX_RESPONSE_BYTES - serializedSize(generator -> writeResponseJson(generator,
            withReports(response, empty))) - (long) reports.size() * TRIM_NOTICE_RESERVE_BYTES;

        record Candidate(int report, int index, Severity severity, long size) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int report = 0; report < reports.size(); report++) {
            ValidationReport source = reports.get(report);
            List<ValidationIssue> reportIssues = issues.get(report);
            for (int index = 0; index < reportIssues.size(); index++) {
                ValidationIssue issue = reportIssues.get(index);
                // One more byte for the separating comma.
                long size = serializedSize(generator -> writeIssue(generator, source, issue)) + 1;
                candidates.add(new Candidate(report, index, issue.severity(), size));
            }
        }
        candidates.sort(Comparator.comparing(Candidate::severity).reversed()
            .thenComparingInt(Candidate::report).thenComparingInt(Candidate::index));

        boolean[][] kept = new boolean[reports.size()][];
        int[] keptCounts = new int[reports.size()];
        for (int report = 0; report < reports.size(); report++) {
            kept[report] = new boolean[issues.get(report).size()];
        }
        for (Candidate candidate : candidates) {
            if (candidate.size() <= budget && keptCounts[candidate.report()] < MAX_ISSUES - 1) {
                kept[candidate.report()][candidate.index()] = true;
                keptCounts[candidate.report()]++;
                budget -= candidate.size();
            }
        }

        List<ValidationReport> trimmed = new ArrayList<>();
        for (int report = 0; report < reports.size(); report++) {
            ValidationReport source = reports.get(report);
            List<ValidationIssue> reportIssues = issues.get(report);
            if (keptCounts[report] == reportIssues.size()) {
                trimmed.add(source);
                continue;
            }
            ValidationReport target = new ValidationReport();
            List<ValidationIssue> omitted = new ArrayList<>();
            for (int index = 0; index < reportIssues.size(); index++) {
                ValidationIssue issue = reportIssues.get(index);
                if (kept[report][index]) {
                    target.add(issue.severity(), issue.layer(), issue.code(), issue.message(), issue.location(),
                        issue.artefact(), source.detailsFor(issue), source.guidanceFor(issue));
                } else {
                    omitted.add(issue);
                }
            }
            addTrimNotice(target, keptCounts[report], reportIssues.size(), omitted);
            trimmed.add(target);
        }
        return withReports(response, trimmed);
    }

    // Stable wire diagnostics. The desktop translates the notice by code and preserves these six counts.
    private static final String TRIM_GUIDANCE = "Fix the findings shown and validate again to see the rest.";

    private static void addTrimNotice(ValidationReport report, int shown, int total, List<ValidationIssue> omitted) {
        Severity highest = omitted.stream().map(ValidationIssue::severity)
            .max(Comparator.naturalOrder()).orElseThrow();
        ValidationLayer layer = omitted.stream().filter(issue -> issue.severity() == highest)
            .findFirst().orElseThrow().layer();
        long fatal = omitted.stream().filter(ValidationIssue::fatal).count();
        long errors = omitted.stream().filter(ValidationIssue::error).count();
        long warnings = omitted.stream().filter(ValidationIssue::warning).count();
        String message = String.format(Locale.ROOT,
            "This report is too large to show in full: %d of %d findings are shown. Not shown: %d fatal errors, "
                + "%d errors, %d warnings, and %d other findings.",
            shown, total, fatal, errors, warnings, omitted.size() - fatal - errors - warnings);
        report.add(highest, layer, TRIM_NOTICE_CODE, message, "", "", ValidationIssueDetails.EMPTY,
            TRIM_GUIDANCE);
    }

    private static ResponseFile withReports(ResponseFile response, List<ValidationReport> reports) {
        List<OutputMetadata> outputs = new ArrayList<>();
        for (int index = 0; index < response.outputs.size(); index++) {
            OutputMetadata output = response.outputs.get(index);
            outputs.add(new OutputMetadata(output.file, output.name, output.kind, output.size, output.sha256,
                reports.get(index + 1)));
        }
        return new ResponseFile(response.requestId, response.status, response.errorCode, response.message,
            reports.get(0), outputs);
    }

    @FunctionalInterface
    private interface JsonWriter {
        void write(JsonGenerator generator) throws IOException;
    }

    private static long serializedSize(JsonWriter writer) throws IOException {
        CountingOutputStream counter = new CountingOutputStream();
        try (JsonGenerator generator = JSON.createGenerator(counter)) {
            writer.write(generator);
        }
        return counter.count;
    }

    private static final class CountingOutputStream extends OutputStream {
        private long count;

        @Override
        public void write(int value) {
            count++;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            count += length;
        }
    }

    /** True when the worker left any response file, valid or not, in its job directory. */
    static boolean hasResponseFiles(Path root) {
        return Files.exists(root.resolve(RESPONSE_META_FILE), LinkOption.NOFOLLOW_LINKS)
            || Files.exists(root.resolve(RESPONSE_FILE), LinkOption.NOFOLLOW_LINKS);
    }

    static ResponseFile readVerifiedResponse(Path root) throws IOException {
        Path metadataPath = WorkerPaths.resolveRegularFile(root, RESPONSE_META_FILE, 16 * 1024, "response metadata");
        ResponseMetadata metadata = readResponseMetadata(metadataPath);
        Path responsePath = WorkerPaths.resolveRegularFile(root, RESPONSE_FILE, MAX_RESPONSE_BYTES, "response");
        long actualSize = Files.size(responsePath);
        if (actualSize != metadata.size) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response size does not match metadata.");
        }
        byte[] responseBytes = Files.readAllBytes(responsePath);
        if (!sha256(responseBytes).equalsIgnoreCase(metadata.sha256)) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response digest does not match metadata.");
        }
        ResponseFile response = readResponse(new ByteArrayInputStream(responseBytes));
        if (!metadata.requestId.isBlank() && !metadata.requestId.equals(response.requestId)) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response metadata request id mismatch.");
        }
        return response;
    }

    private static void writeResponseMetadata(Path root, String requestId, byte[] bytes) throws IOException {
        Path target = WorkerPaths.outputPath(root, RESPONSE_META_FILE);
        Path temporary = WorkerPaths.outputPath(root, ".response.meta.tmp-" + UUID.randomUUID());
        try (OutputStream output = Files.newOutputStream(temporary);
             JsonGenerator generator = JSON.createGenerator(output)) {
            generator.writeStartObject();
            generator.writeNumberField("protocolVersion", PROTOCOL_VERSION);
            generator.writeStringField("requestId", requestId == null ? "" : requestId);
            generator.writeNumberField("size", bytes.length);
            generator.writeStringField("sha256", sha256(bytes));
            generator.writeEndObject();
            generator.flush();
        }
        WorkerPaths.moveAtomically(temporary, target);
    }

    private static ResponseMetadata readResponseMetadata(Path path) throws IOException {
        try (JsonParser parser = JSON.createParser(Files.newInputStream(path))) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response metadata is malformed.");
            }
            Integer version = null;
            String requestId = "";
            Long size = null;
            String hash = null;
            Set<String> fields = new HashSet<>();
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response metadata is malformed.");
                }
                String field = parser.currentName();
                if (!fields.add(field)) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Duplicate response metadata field: " + field);
                }
                JsonToken value = parser.nextToken();
                switch (field) {
                    case "protocolVersion" -> version = readInt(parser, value, field);
                    case "requestId" -> requestId = readString(parser, value, field, 128);
                    case "size" -> size = readLong(parser, value, field);
                    case "sha256" -> hash = readString(parser, value, field, 128);
                    default -> throw new WorkerProtocolException("CORRUPT_RESPONSE", "Unknown response metadata field: " + field);
                }
            }
            if (parser.nextToken() != null || version == null || version != PROTOCOL_VERSION
                || size == null || size < 0 || size > MAX_RESPONSE_BYTES
                || hash == null || !hash.matches("[0-9a-fA-F]{64}")) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response metadata is invalid.");
            }
            return new ResponseMetadata(requestId, size, hash);
        } catch (WorkerProtocolException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Could not read worker response metadata.", "", exception);
        }
    }

    private static ResponseFile readResponse(InputStream input) throws IOException {
        try (JsonParser parser = JSON.createParser(new BoundedInputStream(input, MAX_RESPONSE_BYTES))) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response must be a JSON object.");
            }
            Integer version = null;
            String requestId = "";
            WorkerStatus status = null;
            String errorCode = "";
            String message = "";
            ValidationReport validationReport = new ValidationReport();
            List<OutputMetadata> outputs = List.of();
            Set<String> fields = new HashSet<>();
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response field is malformed.");
                }
                String field = parser.currentName();
                if (!fields.add(field)) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Duplicate response field: " + field);
                }
                JsonToken value = parser.nextToken();
                switch (field) {
                    case "protocolVersion" -> version = readInt(parser, value, field);
                    case "requestId" -> requestId = readString(parser, value, field, 128);
                    case "status" -> status = parseEnum(readString(parser, value, field, 64), WorkerStatus.class, field);
                    case "errorCode" -> errorCode = readString(parser, value, field, 128);
                    case "message" -> message = readString(parser, value, field, MAX_STRING_LENGTH);
                    case "validation" -> validationReport = readReport(parser, value);
                    case "outputs" -> outputs = readOutputs(parser, value);
                    default -> throw new WorkerProtocolException("CORRUPT_RESPONSE", "Unknown response field: " + field);
                }
            }
            if (parser.nextToken() != null || version == null || version != PROTOCOL_VERSION || status == null) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker response is incomplete.");
            }
            return new ResponseFile(requestId, status, errorCode, message, validationReport, outputs);
        } catch (WorkerProtocolException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Could not parse worker response.", "", exception);
        }
    }

    private static List<OutputMetadata> readOutputs(JsonParser parser, JsonToken token) throws IOException {
        require(token, JsonToken.START_ARRAY, "outputs");
        List<OutputMetadata> outputs = new ArrayList<>();
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            if (outputs.size() >= MAX_OUTPUTS) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker returned too many outputs.");
            }
            require(parser.currentToken(), JsonToken.START_OBJECT, "output");
            Set<String> fields = new HashSet<>();
            String file = null;
            String name = "output.bin";
            String kind = "binary";
            Long size = null;
            String hash = null;
            ValidationReport report = new ValidationReport();
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                require(parser.currentToken(), JsonToken.FIELD_NAME, "output field");
                String field = parser.currentName();
                if (!fields.add(field)) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Duplicate output field: " + field);
                }
                JsonToken value = parser.nextToken();
                switch (field) {
                    case "file" -> file = readString(parser, value, field, 255);
                    case "name" -> name = readString(parser, value, field, 255);
                    case "kind" -> kind = readString(parser, value, field, 64);
                    case "size" -> size = readLong(parser, value, field);
                    case "sha256" -> hash = readString(parser, value, field, 128);
                    case "validation" -> report = readReport(parser, value);
                    default -> throw new WorkerProtocolException("CORRUPT_RESPONSE", "Unknown output field: " + field);
                }
            }
            if (file == null || size == null || size < 0 || size > MAX_OUTPUT_BYTES
                || hash == null || !hash.matches("[0-9a-fA-F]{64}")) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker output metadata is incomplete.");
            }
            WorkerPaths.requireSingleEntryName(file, "output.file");
            outputs.add(new OutputMetadata(file, name, kind, size, hash, report));
        }
        return List.copyOf(outputs);
    }

    private static ValidationReport readReport(JsonParser parser, JsonToken token) throws IOException {
        require(token, JsonToken.START_ARRAY, "validation");
        ValidationReport report = new ValidationReport();
        int count = 0;
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            if (++count > MAX_ISSUES) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker returned too many validation findings.");
            }
            require(parser.currentToken(), JsonToken.START_OBJECT, "validation issue");
            Set<String> fields = new HashSet<>();
            String severity = null;
            String layer = null;
            String code = "";
            String message = "";
            String location = "";
            String artefact = "";
            String sourceLocation = "";
            String test = "";
            String role = "";
            String guidance = "";
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                require(parser.currentToken(), JsonToken.FIELD_NAME, "validation field");
                String field = parser.currentName();
                if (!fields.add(field)) {
                    throw new WorkerProtocolException("CORRUPT_RESPONSE", "Duplicate validation field: " + field);
                }
                JsonToken value = parser.nextToken();
                switch (field) {
                    case "severity" -> severity = readString(parser, value, field, 64);
                    case "layer" -> layer = readString(parser, value, field, 64);
                    case "code" -> code = readString(parser, value, field, MAX_STRING_LENGTH);
                    case "message" -> message = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "location" -> location = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "artefact" -> artefact = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "sourceLocation" -> sourceLocation = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "test" -> test = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "role" -> role = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    case "guidance" -> guidance = readString(parser, value, field, MAX_VALIDATION_TEXT_LENGTH);
                    default -> throw new WorkerProtocolException("CORRUPT_RESPONSE", "Unknown validation field: " + field);
                }
            }
            if (severity == null || layer == null) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Validation finding is incomplete.");
            }
            try {
                report.add(Severity.valueOf(severity), ValidationLayer.valueOf(layer), code, message,
                    location, artefact, new ValidationIssueDetails(sourceLocation, test, role), guidance);
            } catch (IllegalArgumentException exception) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Unknown validation enum value.", "", exception);
            }
        }
        return report;
    }

    static ResponseFile responseFromReports(String requestId, ValidationReport report) {
        return new ResponseFile(requestId, WorkerStatus.SUCCESS, "", "", report, List.of());
    }

    static ResponseFile responseFromOutputs(String requestId, List<ProducedOutput> produced) throws IOException {
        List<OutputMetadata> metadata = new ArrayList<>();
        long totalBytes = 0;
        for (ProducedOutput output : produced) {
            Path path = output.path();
            if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)) {
                throw new IOException("Worker output is not a regular file: " + path);
            }
            long size = Files.size(path);
            if (size > MAX_OUTPUT_BYTES) {
                throw new IOException("Worker output exceeds the output limit.");
            }
            if (size > MAX_TOTAL_OUTPUT_BYTES - totalBytes) {
                throw new IOException("Worker outputs exceed the aggregate output limit.");
            }
            totalBytes += size;
            metadata.add(new OutputMetadata(path.getFileName().toString(), output.name(), output.kind(),
                size, sha256(path), output.validationReport()));
        }
        return new ResponseFile(requestId, WorkerStatus.SUCCESS, "", "", new ValidationReport(), metadata);
    }

    static ResponseFile errorResponse(String requestId, String errorCode, String message) {
        return new ResponseFile(requestId, WorkerStatus.FAILED, errorCode, boundedMessage(message),
            new ValidationReport(), List.of());
    }

    private static void writeResponseJson(JsonGenerator generator, ResponseFile response) throws IOException {
        generator.writeStartObject();
        generator.writeNumberField("protocolVersion", PROTOCOL_VERSION);
        generator.writeStringField("requestId", response.requestId);
        generator.writeStringField("status", response.status.name());
        generator.writeStringField("errorCode", response.errorCode);
        generator.writeStringField("message", response.message);
        writeReport(generator, "validation", response.validationReport);
        generator.writeArrayFieldStart("outputs");
        for (OutputMetadata output : response.outputs) {
            generator.writeStartObject();
            generator.writeStringField("file", output.file);
            generator.writeStringField("name", output.name);
            generator.writeStringField("kind", output.kind);
            generator.writeNumberField("size", output.size);
            generator.writeStringField("sha256", output.sha256);
            writeReport(generator, "validation", output.validationReport);
            generator.writeEndObject();
        }
        generator.writeEndArray();
        generator.writeEndObject();
    }

    private static void writeReport(JsonGenerator generator, String field, ValidationReport report)
            throws IOException {
        generator.writeArrayFieldStart(field);
        if (report != null) {
            for (var issue : report.issues()) {
                writeIssue(generator, report, issue);
            }
        }
        generator.writeEndArray();
    }

    private static void writeIssue(JsonGenerator generator, ValidationReport report, ValidationIssue issue)
            throws IOException {
        ValidationIssueDetails details = report.detailsFor(issue);
        generator.writeStartObject();
        generator.writeStringField("severity", issue.severity().name());
        generator.writeStringField("layer", issue.layer().name());
        generator.writeStringField("code", issue.code());
        generator.writeStringField("message", issue.message());
        generator.writeStringField("location", issue.location());
        generator.writeStringField("artefact", issue.artefact());
        generator.writeStringField("sourceLocation", details.sourceLocation());
        generator.writeStringField("test", details.test());
        generator.writeStringField("role", details.role());
        generator.writeStringField("guidance", report.guidanceFor(issue));
        generator.writeEndObject();
    }

    private static String readString(JsonParser parser, JsonToken token, String field, int max)
            throws IOException {
        require(token, JsonToken.VALUE_STRING, field);
        String value = parser.getText();
        if (value.length() > max) {
            throw new WorkerProtocolException("VALUE_TOO_LARGE", field + " is too long.");
        }
        return value;
    }

    private static String readOptionalString(JsonParser parser, JsonToken token, String field, int max)
            throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        return readString(parser, token, field, max);
    }

    private static int readInt(JsonParser parser, JsonToken token, String field) throws IOException {
        require(token, JsonToken.VALUE_NUMBER_INT, field);
        try {
            return parser.getIntValue();
        } catch (RuntimeException exception) {
            throw new WorkerProtocolException("INVALID_NUMBER", field + " is not a valid integer.", "", exception);
        }
    }

    private static long readLong(JsonParser parser, JsonToken token, String field) throws IOException {
        require(token, JsonToken.VALUE_NUMBER_INT, field);
        try {
            return parser.getLongValue();
        } catch (RuntimeException exception) {
            throw new WorkerProtocolException("INVALID_NUMBER", field + " is not a valid number.", "", exception);
        }
    }

    private static <E extends Enum<E>> E parseEnum(String value, Class<E> type, String field)
            throws WorkerProtocolException {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException exception) {
            throw new WorkerProtocolException("INVALID_ENUM", "Unknown " + field + " value.");
        }
    }

    private static void require(JsonToken actual, JsonToken expected, String field)
            throws WorkerProtocolException {
        if (actual != expected) {
            throw new WorkerProtocolException("INVALID_TYPE", field + " must be " + expected.name() + ".");
        }
    }

    private static void requireRequestId(String requestId) throws WorkerProtocolException {
        if (requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new WorkerProtocolException("INVALID_REQUEST_ID", "Request id is invalid.", requestId);
        }
    }

    private static String boundedMessage(String message) {
        String value = message == null ? "" : message.strip();
        if (value.length() <= MAX_STRING_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_STRING_LENGTH);
    }

    static String sha256(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = digest();
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return HEX.formatHex(digest.digest());
        }
    }

    static String sha256(byte[] bytes) {
        MessageDigest digest = digest();
        return HEX.formatHex(digest.digest(bytes));
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JDK SHA-256 is unavailable", exception);
        }
    }

    private record ResponseMetadata(String requestId, long size, String sha256) {
    }

    private static final class BoundedInputStream extends InputStream {
        private final InputStream delegate;
        private final long limit;
        private long count;

        private BoundedInputStream(InputStream delegate, long limit) {
            this.delegate = delegate;
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0 && ++count > limit) {
                throw new WorkerProtocolException("PAYLOAD_TOO_LARGE", "Worker JSON document exceeds its limit.");
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int value = delegate.read(bytes, offset, length);
            if (value > 0) {
                count += value;
                if (count > limit) {
                    throw new WorkerProtocolException("PAYLOAD_TOO_LARGE", "Worker JSON document exceeds its limit.");
                }
            }
            return value;
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}

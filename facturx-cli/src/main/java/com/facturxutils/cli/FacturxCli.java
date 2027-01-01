package com.facturxutils.cli;

import com.facturxutils.core.CommandLinePaths;
import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxException;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.RuleSetVersions;
import com.facturxutils.core.SaveResult;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The command line. The desktop JAR runs it too, when its first argument is not an invoice to open.
 */
public final class FacturxCli {
    private FacturxCli() {
    }

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, PrintStream output, PrintStream error) {
        if (args.length == 0 || "help".equals(args[0]) || "--help".equals(args[0])) {
            usage(output);
            return 0;
        }
        if ("--version".equals(args[0]) || "version".equals(args[0])) {
            output.println("Fakt-utils CLI " + version());
            return 0;
        }

        FacturxService service = new FacturxService();
        try {
            switch (args[0]) {
                case "inspect" -> {
                    requireArgumentCount(args, 2, "inspect <invoice.pdf|invoice.xml>");
                    inspect(service, requirePath(args, 1), output);
                }
                case "extract" -> {
                    requireArgumentCount(args, 3, "extract <invoice.pdf> <xmlOut>");
                    extract(service, args, output);
                }
                case "validate" -> validate(service, requirePath(args, 1), ruleSetVersion(args), output);
                case "save" -> {
                    requireArgumentCount(args, 3, "save <invoice.pdf|invoice.xml> <editedXml>");
                    save(service, args, output);
                }
                default -> throw new FacturxException("Unknown command: " + args[0]);
            }
            // A PrintStream keeps write failures to itself: a closed pipe must not end with exit code 0.
            if (output.checkError()) {
                error.println(jsonError("Could not write the result to standard output."));
                return 2;
            }
            return 0;
        } catch (Exception e) {
            String message = e instanceof FacturxException
                ? e.getMessage()
                : "Command failed: " + safeMessage(e);
            error.println(jsonError(message));
            return 2;
        } catch (Throwable fatal) {
            // StackOverflowError, OutOfMemoryError, ServiceConfigurationError: still JSON, still exit 2.
            error.println(jsonError("Command failed: " + fatal.getClass().getSimpleName()));
            return 2;
        }
    }

    private static void inspect(FacturxService service, Path invoice, PrintStream output) {
        FacturxDocument document = service.open(invoice);
        InvoiceSummary summary = document.summary();
        ValidationReport report = document.validationReport();
        output.println("{"
            + "\"source\":\"" + escape(document.sourcePath().toString()) + "\","
            + "\"type\":\"" + escape(document.sourceType().name()) + "\","
            + "\"format\":\"" + escape(document.formatName()) + "\","
            + "\"pages\":" + document.pdfPageCount() + ","
            + "\"invoiceId\":\"" + escape(summary.invoiceId()) + "\","
            + "\"seller\":\"" + escape(summary.sellerName()) + "\","
            + "\"buyer\":\"" + escape(summary.buyerName()) + "\","
            + "\"currency\":\"" + escape(summary.currency()) + "\","
            + "\"grandTotal\":\"" + escape(summary.grandTotal()) + "\","
            + "\"syntax\":\"" + escape(summary.syntaxId()) + "\","
            + "\"profile\":\"" + escape(summary.profileName()) + "\","
            + "\"guideline\":\"" + escape(summary.guidelineId()) + "\","
            + "\"vesId\":\"" + escape(summary.vesId()) + "\","
            + "\"validation\":\"" + escape(report.summary()) + "\","
            + "\"fatalCount\":" + report.fatalCount() + ","
            + "\"errorCount\":" + report.errorCount() + ","
            + "\"blockingCount\":" + report.blockingCount() + ","
            + "\"warningCount\":" + report.warningCount()
            + "}");
    }

    private static void extract(FacturxService service, String[] args, PrintStream output) throws Exception {
        Path pdf = requirePath(args, 1);
        Path outputPath = requireOutputPath(args, 2);
        if (sameFile(pdf, outputPath)) {
            throw new FacturxException("The output file is the input PDF; choose another name for the XML.");
        }
        service.saveXmlWithoutValidation(outputPath, service.extractPrimaryXml(pdf));
        output.println("{\"wrote\":\"" + escape(outputPath.toAbsolutePath().toString()) + "\"}");
    }

    private static void validate(FacturxService service, Path invoice, String ruleSetVersion, PrintStream output)
        throws Exception {
        ValidationReport report;
        if (isPdf(invoice)) {
            report = service.validatePdf(invoice, ValidationProfile.DEFAULT, ruleSetVersion);
        } else if (invoice.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) {
            report = service.validateXml(service.readXmlFile(invoice), invoice.getFileName().toString(),
                ValidationProfile.DEFAULT, ruleSetVersion);
        } else {
            throw new FacturxException("Open a Factur-X .pdf file or a standalone .xml invoice using CII, UBL, ebInterface, FatturaPA or KSeF syntax.");
        }
        // A version the rule set does not register is a mistake in the command line, not a finding.
        for (ValidationIssue issue : report.issues()) {
            if (RuleSetVersions.UNAVAILABLE_CODE.equals(issue.code())) {
                throw new FacturxException(issue.message());
            }
        }
        printReport(report, output);
    }

    private static boolean sameFile(Path first, Path second) {
        try {
            if (Files.exists(first) && Files.exists(second)) {
                return Files.isSameFile(first, second);
            }
        } catch (java.io.IOException ignored) {
            // Fall through to the textual comparison.
        }
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }

    /** The optional {@code --rule-set-version <version>} after the invoice of {@code validate}; empty when absent. */
    private static String ruleSetVersion(String[] args) {
        if (args.length <= 2) {
            return "";
        }
        if (args.length == 4 && "--rule-set-version".equals(args[2]) && !args[3].isBlank()) {
            return args[3].strip();
        }
        throw new FacturxException("Unknown validate option. Usage: validate <invoice> [--rule-set-version <version>]");
    }

    private static void save(FacturxService service, String[] args, PrintStream output) throws Exception {
        Path invoice = requirePath(args, 1);
        Path editedXml = requirePath(args, 2);
        // The strict save validates the edited XML; the original's own report is not needed.
        FacturxDocument document = service.openWithoutValidation(invoice);
        SaveResult result = service.saveInvoice(document, service.readXmlFile(editedXml));
        output.println("{"
            + "\"wrote\":\"" + escape(result.outputPath().toString()) + "\","
            + "\"fatalCount\":" + result.validationReport().fatalCount() + ","
            + "\"errorCount\":" + result.validationReport().errorCount() + ","
            + "\"blockingCount\":" + result.validationReport().blockingCount() + ","
            + "\"warningCount\":" + result.validationReport().warningCount()
            + "}");
    }

    private static void printReport(ValidationReport report, PrintStream output) {
        List<ValidationIssue> issues = report.issues();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"fatalCount\":").append(report.fatalCount())
            .append(",\"errorCount\":").append(report.errorCount())
            .append(",\"blockingCount\":").append(report.blockingCount())
            .append(",\"warningCount\":").append(report.warningCount())
            .append(",\"summary\":\"").append(escape(report.summary())).append("\",")
            .append("\"issues\":[");
        for (int i = 0; i < issues.size(); i++) {
            ValidationIssue issue = issues.get(i);
            ValidationIssueDetails details = report.detailsFor(issue);
            if (i > 0) {
                sb.append(',');
            }
            sb.append('{')
                .append("\"severity\":\"").append(escape(issue.severity().name())).append("\",")
                .append("\"layer\":\"").append(escape(issue.layer().name())).append("\",")
                .append("\"validationLib\":\"").append(escape(issue.validationLibLabel())).append("\",")
                .append("\"code\":\"").append(escape(issue.code())).append("\",")
                .append("\"message\":\"").append(escape(issue.message())).append("\",")
                .append("\"location\":\"").append(escape(issue.location())).append("\",")
                .append("\"artefact\":\"").append(escape(issue.artefact())).append("\",")
                .append("\"sourceLocation\":\"").append(escape(details.sourceLocation())).append("\",")
                .append("\"guidance\":\"").append(escape(report.guidanceFor(issue))).append("\",")
                .append("\"test\":\"").append(escape(details.test())).append("\",")
                .append("\"role\":\"").append(escape(details.role())).append("\"")
                .append('}');
        }
        sb.append(']');
        RuleSetVersions.of(report).ifPresent(versions -> {
            sb.append(",\"ruleSet\":{\"id\":\"").append(escape(versions.ruleSet()))
                .append("\",\"name\":\"").append(escape(versions.usedName()))
                .append("\",\"version\":\"").append(escape(versions.usedVersion()))
                .append("\",\"latestVersion\":\"").append(escape(versions.latestVersion()))
                .append("\",\"defaultVersion\":\"").append(escape(versions.defaultVersion()))
                .append("\",\"versions\":[");
            for (int i = 0; i < versions.versions().size(); i++) {
                sb.append(i > 0 ? "," : "").append('"').append(escape(versions.versions().get(i))).append('"');
            }
            sb.append("],\"names\":[");
            for (int i = 0; i < versions.names().size(); i++) {
                sb.append(i > 0 ? "," : "").append('"').append(escape(versions.names().get(i))).append('"');
            }
            sb.append("]}");
        });
        sb.append('}');
        output.println(sb);
    }

    /** An existing file or folder named by the argument, found again if the code page lost characters. */
    private static Path requirePath(String[] args, int index) {
        String argument = requireArgument(args, index);
        if (!CommandLinePaths.argumentsMayLoseCharacters()) {
            return Path.of(argument);
        }
        List<Path> found = CommandLinePaths.candidates(argument);
        if (found.size() == 1) {
            return found.getFirst();
        }
        if (found.size() > 1) {
            throw ambiguous(argument, found);
        }
        return asWritten(argument);
    }

    /** A file to write: an existing one as above, or a new name in a folder found that way. */
    private static Path requireOutputPath(String[] args, int index) {
        String argument = requireArgument(args, index);
        if (!CommandLinePaths.argumentsMayLoseCharacters()) {
            return Path.of(argument);
        }
        List<Path> found = CommandLinePaths.candidates(argument);
        if (found.size() == 1) {
            Path existing = found.getFirst();
            if (!CommandLinePaths.namesExactly(argument, existing)) {
                // Never overwrite a file the argument only resembles: ref.xml must not replace réf.xml.
                throw new FacturxException("The output " + argument + " is not the existing file "
                    + existing + ", but could be read as it. Give the exact name of the file to replace, "
                    + "or a name that no file in that folder resembles.");
            }
            return existing;
        }
        if (found.size() > 1) {
            throw ambiguous(argument, found);
        }
        int separator = Math.max(argument.lastIndexOf('\\'), argument.lastIndexOf('/'));
        String name = argument.substring(separator + 1);
        if (separator < 0 || name.isEmpty() || name.indexOf('?') >= 0) {
            return asWritten(argument);
        }
        String folderArgument = argument.substring(0, separator);
        if (folderArgument.isEmpty() || folderArgument.matches("[A-Za-z]:")) {
            return asWritten(argument);
        }
        List<Path> folders = CommandLinePaths.candidates(folderArgument).stream()
            .filter(Files::isDirectory)
            .toList();
        if (folders.size() > 1) {
            throw ambiguous(folderArgument, folders);
        }
        return folders.isEmpty() ? asWritten(argument) : folders.getFirst().resolve(name);
    }

    /** Refuses a command line with more arguments than {@code usage} takes, before any file is read or written. */
    private static void requireArgumentCount(String[] args, int count, String usage) {
        if (args.length > count) {
            throw new FacturxException("Unexpected argument: " + args[count] + ". Usage: " + usage);
        }
    }

    private static String requireArgument(String[] args, int index) {
        if (args.length <= index) {
            throw new FacturxException("Missing required argument.");
        }
        return args[index];
    }

    private static Path asWritten(String argument) {
        try {
            return Path.of(argument);
        } catch (InvalidPathException e) {
            throw new FacturxException("Path not found: " + argument + ". " + CODE_PAGE_NOTE
                + " No existing path matches it.", e);
        }
    }

    private static FacturxException ambiguous(String argument, List<Path> found) {
        StringBuilder paths = new StringBuilder();
        for (Path path : found) {
            paths.append(paths.isEmpty() ? "" : "; ").append(path);
        }
        return new FacturxException("Ambiguous path: " + argument + ". " + CODE_PAGE_NOTE
            + " It matches " + found.size() + " paths (" + paths + "), so none is used."
            + " Rename one of them or give a path whose names the code page can show.");
    }

    private static final String CODE_PAGE_NOTE = "Windows passed this argument through its ANSI code page,"
        + " which replaces the characters that page lacks.";

    private static String version() {
        String version = FacturxCli.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "development build" : version;
    }

    private static boolean isPdf(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private static void usage(PrintStream output) {
        output.println("""
            Usage:
              fakt-utils inspect <invoice.pdf|invoice.xml>
              fakt-utils extract <invoice.pdf> <xmlOut>
              fakt-utils validate <invoice.pdf|invoice.xml> [--rule-set-version <version>]
              fakt-utils save <invoice.pdf|invoice.xml> <editedXml>
              fakt-utils --version
            """);
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
            ? exception.getClass().getSimpleName()
            : message;
    }

    private static String jsonError(String message) {
        return "{\"error\":\"" + escape(message) + "\"}";
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    // Everything outside printable ASCII is escaped, so the JSON survives any
                    // console code page (Windows writes System.out in the ANSI/OEM page).
                    if (ch < 0x20 || ch > 0x7e) {
                        escaped.append(String.format("\\u%04x", (int) ch));
                    } else {
                        escaped.append(ch);
                    }
                }
            }
        }
        return escaped.toString();
    }
}

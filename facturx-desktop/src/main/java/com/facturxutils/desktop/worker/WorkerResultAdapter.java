package com.facturxutils.desktop.worker;

import com.facturxutils.core.CiiToUblResult;
import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.InvoiceSourceType;
import com.facturxutils.core.UblToCiiResult;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.core.internal.XmlSupport;

import java.io.IOException;
import java.nio.file.Path;
/**
 * Converts worker wire results into the immutable core value types consumed by
 * the desktop UI.  This boundary deliberately does not parse or validate the
 * returned XML again in the parent process.
 */
public final class WorkerResultAdapter {
    public static final String TRIM_NOTICE_CODE = WorkerProtocol.TRIM_NOTICE_CODE;

    private WorkerResultAdapter() {
    }

    public static ValidationReport validationReport(WorkerResult result) {
        requireSuccess(result);
        return result.validationReport();
    }

    public static byte[] singleOutputBytes(WorkerResult result, String expectedKind) {
        requireSuccess(result);
        if (result.outputs().size() != 1) {
            throw new IllegalStateException("Worker returned " + result.outputs().size()
                + " outputs; exactly one was expected.");
        }
        WorkerOutput output = result.outputs().getFirst();
        if (expectedKind != null && !expectedKind.isBlank()
            && !expectedKind.equalsIgnoreCase(output.kind())) {
            throw new IllegalStateException("Worker returned an unexpected output kind.");
        }
        return output.bytes();
    }

    public static FacturxDocument openedPdf(WorkerResult result, Path sourcePath) {
        requireSuccess(result);
        WorkerOutput xml = null;
        WorkerOutput metadata = null;
        for (WorkerOutput output : result.outputs()) {
            if ("invoice-xml".equalsIgnoreCase(output.kind())) {
                xml = output;
            } else if ("invoice-metadata".equalsIgnoreCase(output.kind())) {
                metadata = output;
            } else {
                throw new IllegalStateException("Worker returned an unexpected PDF inspection output kind.");
            }
        }
        if (xml == null || metadata == null || result.outputs().size() != 2) {
            throw new IllegalStateException("Worker did not return complete PDF inspection outputs.");
        }
        try {
            byte[] invoiceXml = xml.bytes();
            WorkerDocumentMetadata.Decoded decoded = WorkerDocumentMetadata.decode(metadata.bytes());
            return new FacturxDocument(
                sourcePath.toAbsolutePath().normalize(),
                InvoiceSourceType.PDF,
                decoded.pageCount(),
                invoiceXml,
                XmlSupport.decode(invoiceXml),
                decoded.summary(),
                new ValidationReport(),
                decoded.summary().vesId());
        } catch (IOException exception) {
            throw new IllegalStateException("Worker returned invalid PDF inspection metadata.", exception);
        }
    }

    public static UblToCiiResult ublToCii(WorkerResult result, Path sourceInvoice) {
        WorkerOutput output = singleOutput(result, "xml");
        return new UblToCiiResult(output.bytes(), suggestedPath(sourceInvoice, output.name()));
    }

    public static CiiToUblResult ciiToUbl(WorkerResult result, Path sourceInvoice) {
        WorkerOutput output = singleOutput(result, "xml");
        return new CiiToUblResult(output.bytes(), suggestedPath(sourceInvoice, output.name()));
    }

    private static WorkerOutput singleOutput(WorkerResult result, String expectedKind) {
        requireSuccess(result);
        if (result.outputs().size() != 1) {
            throw new IllegalStateException("Worker returned " + result.outputs().size()
                + " outputs; exactly one was expected.");
        }
        WorkerOutput output = result.outputs().getFirst();
        if (expectedKind != null && !expectedKind.isBlank()
            && !expectedKind.equalsIgnoreCase(output.kind())) {
            throw new IllegalStateException("Worker returned an unexpected output kind.");
        }
        return output;
    }

    private static Path suggestedPath(Path sourceInvoice, String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalStateException("Worker output name is missing.");
        }
        Path outputName = Path.of(name);
        if (outputName.getNameCount() != 1 || outputName.isAbsolute()) {
            throw new IllegalStateException("Worker output name is not a single relative file name.");
        }
        Path source = sourceInvoice == null ? null : sourceInvoice.toAbsolutePath().normalize();
        Path parent = source == null ? null : source.getParent();
        return parent == null ? outputName : parent.resolve(outputName).normalize();
    }

    private static void requireSuccess(WorkerResult result) {
        if (result == null) {
            throw new IllegalStateException("Worker did not return a result.");
        }
        if (result.status() != WorkerStatus.SUCCESS) {
            String code = result.errorCode().isBlank() ? result.status().name() : result.errorCode();
            String message = result.message().isBlank() ? "Worker operation failed." : result.message();
            if (code.startsWith("CORE_")) {
                try {
                    var reason = com.facturxutils.core.FacturxException.Code.valueOf(code.substring(5));
                    throw new com.facturxutils.core.FacturxException(reason, message);
                } catch (IllegalArgumentException unknownCode) {
                    // A newer worker can supply a code this client does not know.
                }
            }
            throw new IllegalStateException(code + ": " + message);
        }
    }
}

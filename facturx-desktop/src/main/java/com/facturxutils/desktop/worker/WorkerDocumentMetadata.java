package com.facturxutils.desktop.worker;

import com.facturxutils.core.InvoiceSummary;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;

/** Small, bounded binary sidecar for PDF inspection results. */
final class WorkerDocumentMetadata {
    private static final int MAGIC = 0x50554931;
    private static final int VERSION = 1;
    private static final int FIELD_COUNT = 13;
    private static final int MAX_FIELD_BYTES = 64 * 1024;
    private static final int MAX_METADATA_BYTES = 1024 * 1024;
    private static final WorkerBinaryCodec CODEC = new WorkerBinaryCodec("PDF inspection metadata", MAX_FIELD_BYTES, 0);

    private WorkerDocumentMetadata() {
    }

    record Decoded(int pageCount, InvoiceSummary summary) {
    }

    static byte[] encode(int pageCount, InvoiceSummary summary) throws IOException {
        if (pageCount < 1 || pageCount > 1_000) {
            throw new IOException("PDF page count is outside the supported range.");
        }
        InvoiceSummary value = summary == null ? InvoiceSummary.empty() : summary;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeInt(pageCount);
            CODEC.writeString(output, value.invoiceId());
            CODEC.writeString(output, value.typeCode());
            CODEC.writeString(output, value.issueDate());
            CODEC.writeString(output, value.sellerName());
            CODEC.writeString(output, value.buyerName());
            CODEC.writeString(output, value.currency());
            output.writeInt(value.lineCount());
            CODEC.writeString(output, value.taxTotal());
            CODEC.writeString(output, value.grandTotal());
            CODEC.writeString(output, value.duePayable());
            CODEC.writeString(output, value.guidelineId());
            CODEC.writeString(output, value.syntaxId());
            CODEC.writeString(output, value.profileName());
            CODEC.writeString(output, value.vesId());
        }
        if (bytes.size() > MAX_METADATA_BYTES) {
            throw new IOException("PDF inspection metadata exceeds its size limit.");
        }
        return bytes.toByteArray();
    }

    static Decoded decode(byte[] encoded) throws IOException {
        if (encoded == null || encoded.length == 0 || encoded.length > MAX_METADATA_BYTES) {
            throw new IOException("PDF inspection metadata is empty or exceeds its size limit.");
        }
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded))) {
            if (input.readInt() != MAGIC || input.readInt() != VERSION) {
                throw new IOException("PDF inspection metadata has an unsupported format.");
            }
            int pageCount = input.readInt();
            if (pageCount < 1 || pageCount > 1_000) {
                throw new IOException("PDF inspection metadata contains an invalid page count.");
            }
            String[] fields = new String[FIELD_COUNT];
            for (int index = 0; index < 6; index++) {
                fields[index] = CODEC.readString(input);
            }
            int lineCount = input.readInt();
            if (lineCount < 0) {
                throw new IOException("PDF inspection metadata contains an invalid line count.");
            }
            for (int index = 6; index < FIELD_COUNT; index++) {
                fields[index] = CODEC.readString(input);
            }
            if (input.read() != -1) {
                throw new IOException("PDF inspection metadata contains trailing data.");
            }
            InvoiceSummary summary = new InvoiceSummary(
                fields[0], fields[1], fields[2], fields[3], fields[4], fields[5],
                lineCount, fields[6], fields[7], fields[8], fields[9], fields[10],
                fields[11], fields[12]);
            return new Decoded(pageCount, summary);
        } catch (EOFException exception) {
            throw new IOException("PDF inspection metadata is truncated.", exception);
        }
    }

}

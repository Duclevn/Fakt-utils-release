package com.facturxutils.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.filter.Filter;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;

/**
 * Decodes a PDF stream with a ceiling on the decoded size. PDFBox's own {@code createInputStream()}
 * decodes the whole stream into memory before the caller can look at a single byte, so a deflate
 * bomb (1 MiB on disk, 1 GiB decoded) would pass the 10 MiB XML limit and exhaust the heap. Here
 * every filter runs into a sink that stops the decode once the limit is passed.
 *
 * <p>{@link #requireAttachmentsWithinLimits(Path)} applies the same ceiling to the attachments of a
 * PDF before a library that decodes them without a limit (Kaltblut) gets the file.
 */
final class BoundedPdfStream {
    private static final int MAX_TREE_DEPTH = 32;
    private static final COSName AF = COSName.getPDFName("AF");

    private BoundedPdfStream() {
    }

    /** Decodes {@code stream} and returns its bytes; fails with a {@link FacturxException} past {@code maxBytes}. */
    static byte[] read(COSStream stream, long maxBytes, String description) throws IOException {
        return decode(stream, maxBytes, description, true);
    }

    /** Decodes {@code stream} only to count its bytes; fails with a {@link FacturxException} past {@code maxBytes}. */
    static void requireWithin(COSStream stream, long maxBytes, String description) throws IOException {
        decode(stream, maxBytes, description, false);
    }

    private static byte[] decode(COSStream stream, long maxBytes, String description, boolean keepResult)
        throws IOException {
        List<COSName> filters = filterNames(stream.getFilters());
        try (InputStream raw = stream.createRawInputStream()) {
            InputStream current = raw;
            if (filters.isEmpty()) {
                LimitedSink sink = new LimitedSink(maxBytes, keepResult);
                try {
                    current.transferTo(sink);
                } catch (IOException e) {
                    if (!sink.exceeded()) {
                        throw e;
                    }
                    throw new FacturxException(FacturxException.Code.PDF_LIMIT, description + " exceeds the " + maxBytes / (1024 * 1024)
                        + " MiB limit.");
                }
                return sink.bytes();
            }
            byte[] last = null;
            for (int index = 0; index < filters.size(); index++) {
                boolean finalStage = index == filters.size() - 1;
                Filter filter = FilterFactory.INSTANCE.getFilter(filters.get(index));
                LimitedSink sink = new LimitedSink(maxBytes, !finalStage || keepResult);
                try {
                    filter.decode(current, sink, stream, index);
                } catch (IOException e) {
                    if (!sink.exceeded()) {
                        throw e;
                    }
                }
                // PDFBox's Flate filter keeps what it decoded when its output fails, so the flag, not
                // the exception, says the limit was passed.
                if (sink.exceeded()) {
                    throw new FacturxException(FacturxException.Code.PDF_LIMIT, description + " exceeds the " + maxBytes / (1024 * 1024)
                        + " MiB limit.");
                }
                last = sink.bytes();
                if (!finalStage) {
                    current = new ByteArrayInputStream(last);
                }
            }
            return last;
        }
    }

    private static List<COSName> filterNames(COSBase filters) {
        List<COSName> names = new ArrayList<>();
        if (filters instanceof COSName name) {
            names.add(name);
        } else if (filters instanceof COSArray array) {
            for (COSBase item : array) {
                COSBase resolved = item instanceof COSObject object ? object.getObject() : item;
                if (resolved instanceof COSName name) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    /**
     * Fails with a {@link FacturxException} when an embedded file of the PDF decodes past its limit
     * (10 MiB for an XML attachment, the source-file limit for any other). A PDF that cannot be read
     * here is left to the caller's own load, which reports it.
     */
    static void requireAttachmentsWithinLimits(Path pdf) {
        try (PDDocument document = Loader.loadPDF(pdf.toAbsolutePath().toFile())) {
            Set<COSStream> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            COSBase associated = document.getDocumentCatalog().getCOSObject().getDictionaryObject(AF);
            if (associated instanceof COSArray array) {
                for (COSBase item : array) {
                    COSBase resolved = item instanceof COSObject object ? object.getObject() : item;
                    if (resolved instanceof COSDictionary fileSpec) {
                        checkFileSpecification(null, fileSpec, seen);
                    }
                }
            }
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            walk(names.getEmbeddedFiles(), 0, seen);
        } catch (FacturxException e) {
            throw e;
        } catch (IOException | RuntimeException unreadableHere) {
            // The caller's own load of the PDF reports what is wrong with it.
        }
    }

    private static void walk(PDNameTreeNode<PDComplexFileSpecification> tree, int depth, Set<COSStream> seen)
        throws IOException {
        if (tree == null || depth > MAX_TREE_DEPTH) {
            return;
        }
        Map<String, PDComplexFileSpecification> files = tree.getNames();
        if (files != null) {
            for (Map.Entry<String, PDComplexFileSpecification> entry : files.entrySet()) {
                if (entry.getValue() != null) {
                    checkFileSpecification(entry.getKey(), entry.getValue().getCOSObject(), seen);
                }
            }
        }
        List<PDNameTreeNode<PDComplexFileSpecification>> kids = tree.getKids();
        if (kids != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids) {
                walk(kid, depth + 1, seen);
            }
        }
    }

    private static void checkFileSpecification(String treeName, COSDictionary fileSpec, Set<COSStream> seen)
        throws IOException {
        COSBase embedded = fileSpec.getDictionaryObject(COSName.EF);
        if (!(embedded instanceof COSDictionary files)) {
            return;
        }
        String filename = firstNonBlank(fileSpec.getString(COSName.UF), fileSpec.getString(COSName.F), treeName);
        for (COSName key : List.of(COSName.F, COSName.UF)) {
            if (files.getDictionaryObject(key) instanceof COSStream stream && seen.add(stream)) {
                boolean xml = filename.toLowerCase(Locale.ROOT).endsWith(".xml")
                    || String.valueOf(stream.getNameAsString(COSName.SUBTYPE)).toLowerCase(Locale.ROOT)
                        .contains("xml");
                try {
                    if (xml) {
                        requireWithin(stream, FacturxService.MAX_XML_BYTES, "embedded XML attachment");
                    } else {
                        requireWithin(stream, FacturxService.MAX_SOURCE_FILE_BYTES, "embedded attachment");
                    }
                } catch (FacturxException e) {
                    throw e;
                } catch (IOException | RuntimeException corruptStream) {
                    // Not countable here; the real read reports it.
                }
            }
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    /** Counts what it is given and refuses more than the limit; optionally keeps the bytes. */
    private static final class LimitedSink extends OutputStream {
        private final long limit;
        private final ByteArrayOutputStream kept;
        private long count;
        private boolean exceeded;

        LimitedSink(long limit, boolean keep) {
            this.limit = limit;
            this.kept = keep ? new ByteArrayOutputStream() : null;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            if (exceeded || count + length > limit) {
                exceeded = true;
                throw new IOException("Decoded stream is over the limit.");
            }
            count += length;
            if (kept != null) {
                kept.write(buffer, offset, length);
            }
        }

        boolean exceeded() {
            return exceeded;
        }

        byte[] bytes() {
            return kept == null ? null : kept.toByteArray();
        }
    }
}

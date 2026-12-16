package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoundedPdfStreamTest {
    private static final long BOMB_BYTES = 64L * 1024 * 1024;

    @TempDir
    Path directory;

    @Test
    void anEmbeddedXmlThatDecodesPastTheLimitIsRefusedWithoutBeingDecodedInMemory() throws Exception {
        Path pdf = pdfWithAttachment("factur-x.xml", BOMB_BYTES);

        FacturxException failure = assertThrows(FacturxException.class, () -> new FacturxService().extractPrimaryXml(pdf));

        assertTrue(failure.getMessage().contains("exceeds the 10 MiB limit"), failure.getMessage());
    }

    @Test
    void validatingTheSamePdfReportsAFindingInsteadOfFailing() throws Exception {
        Path pdf = pdfWithAttachment("factur-x.xml", BOMB_BYTES);

        ValidationReport report = new FacturxService().validatePdf(pdf);

        assertTrue(report.hasBlockingErrors());
        assertTrue(report.issues().stream().anyMatch(issue -> issue.message().contains("exceeds the 10 MiB limit")));
    }

    @Test
    void aSmallAttachmentStillReadsBack() throws Exception {
        byte[] xml = "<?xml version=\"1.0\"?><root>ok</root>".getBytes(StandardCharsets.UTF_8);
        Path pdf = directory.resolve("small.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            attach(document, "notes.xml", new ByteArrayInputStream(xml));
            document.save(pdf.toFile());
        }
        try (PDDocument document = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) {
            var stream = new PDDocumentNameDictionary(document.getDocumentCatalog()).getEmbeddedFiles()
                .getNames().values().iterator().next().getEmbeddedFile().getCOSObject();
            assertEquals(new String(xml, StandardCharsets.UTF_8),
                new String(BoundedPdfStream.read(stream, 1024, "test"), StandardCharsets.UTF_8));
            var failure = assertThrows(FacturxException.class, () -> BoundedPdfStream.read(stream, 8, "test"));
            assertTrue(failure.getMessage().contains("exceeds"));
        }
        BoundedPdfStream.requireAttachmentsWithinLimits(pdf);
    }

    private Path pdfWithAttachment(String name, long decodedBytes) throws IOException {
        Path pdf = directory.resolve("bomb.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            attach(document, name, new RepeatingStream(decodedBytes));
            document.save(pdf.toFile());
        }
        return pdf;
    }

    private static void attach(PDDocument document, String name, InputStream content) throws IOException {
        PDEmbeddedFile embedded = new PDEmbeddedFile(document, content, COSName.FLATE_DECODE);
        embedded.setSubtype("text/xml");
        PDComplexFileSpecification spec = new PDComplexFileSpecification();
        spec.setFile(name);
        spec.setFileUnicode(name);
        spec.setEmbeddedFile(embedded);
        spec.setEmbeddedFileUnicode(embedded);
        PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
        tree.setNames(Map.of(name, spec));
        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        names.setEmbeddedFiles(tree);
        document.getDocumentCatalog().setNames(names);
    }

    /** Spaces, produced on demand: the test holds no copy of the 64 MiB it pretends to attach. */
    private static final class RepeatingStream extends InputStream {
        private long remaining;

        RepeatingStream(long length) {
            this.remaining = length;
        }

        @Override
        public int read() {
            if (remaining <= 0) {
                return -1;
            }
            remaining--;
            return ' ';
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            if (remaining <= 0) {
                return -1;
            }
            int count = (int) Math.min(length, remaining);
            java.util.Arrays.fill(buffer, offset, offset + count, (byte) ' ');
            remaining -= count;
            return count;
        }
    }
}

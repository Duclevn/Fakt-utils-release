package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Input limits and the PDFBox attachment fallback (audit TD-20, TD-25, TD-26). */
class InputLimitsTest {

    private static final String CII = "<rsm:CrossIndustryInvoice "
        + "xmlns:rsm=\"urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100\"/>";

    @TempDir
    Path temp;

    private final FacturxService service = new FacturxService();

    @Test
    void attachmentFallbackSkipsAnUnrelatedAttachmentOverTheXmlLimit() throws Exception {
        Path pdf = temp.resolve("large-attachment.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            // Name-tree order puts the large scan before the invoice XML.
            Map<String, PDComplexFileSpecification> files = new LinkedHashMap<>();
            files.put("a-scan.bin", attachment(document, "a-scan.bin", "application/octet-stream",
                new byte[(int) FacturxService.MAX_XML_BYTES + 1024]));
            files.put("factur-x.xml", attachment(document, "factur-x.xml", "text/xml",
                CII.getBytes(StandardCharsets.UTF_8)));
            PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
            tree.setNames(files);
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(tree);
            document.getDocumentCatalog().setNames(names);
            document.save(pdf.toFile());
        }

        byte[] xml = FacturxPdfInspectionSupport.extractPrimaryXmlFromAttachments(pdf);

        assertArrayEquals(CII.getBytes(StandardCharsets.UTF_8), xml);
    }

    @Test
    void attachmentFallbackStillRefusesAnInvoiceXmlOverTheLimit() throws Exception {
        Path pdf = temp.resolve("large-xml.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            byte[] big = new byte[(int) FacturxService.MAX_XML_BYTES + 1024];
            PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
            tree.setNames(Map.of("factur-x.xml", attachment(document, "factur-x.xml", "text/xml", big)));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(tree);
            document.getDocumentCatalog().setNames(names);
            document.save(pdf.toFile());
        }

        FacturxException failure = assertThrows(FacturxException.class,
            () -> FacturxPdfInspectionSupport.extractPrimaryXmlFromAttachments(pdf));

        assertTrue(failure.getMessage().contains("MiB limit"), failure.getMessage());
    }

    @Test
    void pdfEntryPointsCheckTheSourceLimitBeforeLoading() throws Exception {
        Path pdf = oversizedPdf();

        FacturxException inspect = assertThrows(FacturxException.class,
            () -> FacturxPdfInspectionSupport.inspectPdf(pdf));
        assertTrue(inspect.getMessage().contains("100 MiB limit"), inspect.getMessage());

        assertEquals(FacturxService.PdfHybridStandard.NONE,
            FacturxPdfInspectionSupport.detectPdfHybridIdentity(pdf).standard());

        FacturxException unsigned = assertThrows(FacturxException.class,
            () -> service.saveUnsignedFacturxCopy(pdf, CII.getBytes(StandardCharsets.UTF_8),
                temp.resolve("copy.pdf")));
        assertTrue(unsigned.getMessage().contains("100 MiB limit"), unsigned.getMessage());
    }

    @Test
    void saveXmlChecksItsInputLikeOverwriteXml() {
        Path target = temp.resolve("saved.xml");

        FacturxException missing = assertThrows(FacturxException.class,
            () -> service.saveXml(target, null, SaveOptions.ALLOW_INVALID_XML, ValidationProfile.DEFAULT));
        assertTrue(missing.getMessage().contains("XML content is required"), missing.getMessage());

        byte[] tooLarge = new byte[(int) FacturxService.MAX_XML_BYTES + 1];
        FacturxException large = assertThrows(FacturxException.class,
            () -> service.saveXml(target, tooLarge, SaveOptions.ALLOW_INVALID_XML, ValidationProfile.DEFAULT));
        assertTrue(large.getMessage().contains("MiB limit"), large.getMessage());
        assertTrue(Files.notExists(target));
    }

    private Path oversizedPdf() throws Exception {
        Path pdf = temp.resolve("oversized.pdf");
        try (FileChannel channel = FileChannel.open(pdf, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            channel.position(FacturxService.MAX_SOURCE_FILE_BYTES);
            channel.write(ByteBuffer.wrap(new byte[] {0}));
        }
        return pdf;
    }

    private static PDComplexFileSpecification attachment(
        PDDocument document, String name, String subtype, byte[] bytes) throws Exception {
        PDComplexFileSpecification specification = new PDComplexFileSpecification();
        specification.setFile(name);
        specification.setFileUnicode(name);
        PDEmbeddedFile data = new PDEmbeddedFile(document, new ByteArrayInputStream(bytes));
        data.setSubtype(subtype);
        specification.setEmbeddedFile(data);
        specification.setEmbeddedFileUnicode(data);
        return specification;
    }
}

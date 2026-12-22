package com.facturxutils.core;

import static com.facturxutils.core.FacturxPdfSupport.*;

import com.facturxutils.core.internal.XmlSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;


final class FacturxPdfInspectionSupport {
    static byte[] extractPrimaryXml(Path pdf) {
        Exception kaltblutFailure = null;
        try {
            FacturxService.requireSourceFileWithinLimit(pdf.toAbsolutePath());
            byte[] xml = KaltblutHybridSupport.extractInvoiceXml(pdf);
            if (xml != null && xml.length > 0) {
                try {
                    XmlSupport.parse(xml);
                    return xml;
                } catch (FacturxException ignored) {
                    // Fall back to the embedded-file structures and choose a parseable invoice XML.
                }
            }
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            kaltblutFailure = e;
        }

        try {
            return extractPrimaryXmlFromAttachments(pdf);
        } catch (FacturxException fallbackFailure) {
            if (kaltblutFailure == null) {
                throw fallbackFailure;
            }
            throw new FacturxException(FacturxException.Code.EXTRACT_XML,
                "Could not extract embedded XML with Kaltblut (" + safe(kaltblutFailure.getMessage())
                    + "); PDFBox fallback also failed: " + fallbackFailure.getMessage(),
                kaltblutFailure);
        }
    }

    static byte[] extractPrimaryXmlFromAttachments(Path pdf) {
        try (PDDocument document = Loader.loadPDF(pdf.toAbsolutePath().toFile())) {
            byte[] associatedXml = extractPrimaryXmlFromAssociatedFiles(document);
            if (associatedXml != null) {
                return associatedXml;
            }
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            PDEmbeddedFilesNameTreeNode embeddedFiles = names.getEmbeddedFiles();
            byte[] xml = extractPrimaryXmlFromTree(embeddedFiles);
            if (xml != null) {
                return xml;
            }
            throw new FacturxException(FacturxException.Code.EMBEDDED_MISSING, "No embedded Factur-X XML was found in the PDF.");
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.READ_ATTACHMENTS, "Could not read embedded PDF attachments: " + e.getMessage(), e);
        }
    }

    private static byte[] extractPrimaryXmlFromAssociatedFiles(PDDocument document) throws IOException {
        COSArray associatedFiles = asArray(document.getDocumentCatalog().getCOSObject().getDictionaryObject(AF));
        if (associatedFiles == null) {
            return null;
        }

        for (COSBase item : associatedFiles) {
            COSDictionary fileSpec = asDictionary(item);
            if (fileSpec == null || !isFacturxFileSpecification(fileSpec)) {
                continue;
            }
            byte[] bytes = bytesFromFileSpecification(fileSpec);
            if (bytes == null || !looksLikeXml(bytes)) {
                continue;
            }
            try {
                XmlSupport.parse(bytes);
                return bytes;
            } catch (FacturxException ignored) {
                // Try the next associated file.
            }
        }
        return null;
    }

    private static byte[] extractPrimaryXmlFromTree(PDNameTreeNode<PDComplexFileSpecification> tree)
        throws IOException {
        if (tree == null) {
            return null;
        }

        Map<String, PDComplexFileSpecification> files = tree.getNames();
        if (files != null) {
            for (Map.Entry<String, PDComplexFileSpecification> entry : files.entrySet()) {
                byte[] xml = xmlFromFileSpecification(entry.getKey(), entry.getValue());
                if (xml != null) {
                    return xml;
                }
            }
        }

        if (tree.getKids() != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : tree.getKids()) {
                byte[] xml = extractPrimaryXmlFromTree(kid);
                if (xml != null) {
                    return xml;
                }
            }
        }
        return null;
    }

    private static byte[] xmlFromFileSpecification(String treeName, PDComplexFileSpecification fileSpec)
        throws IOException {
        if (fileSpec == null) {
            return null;
        }

        String filename = firstNonBlank(fileSpec.getFilename(), fileSpec.getFileUnicode(), treeName);
        PDEmbeddedFile embeddedFile = fileSpec.getEmbeddedFileUnicode();
        if (embeddedFile == null) {
            embeddedFile = fileSpec.getEmbeddedFile();
        }
        if (embeddedFile == null) {
            return null;
        }

        byte[] bytes;
        try {
            bytes = BoundedPdfStream.read(embeddedFile.getCOSObject(), FacturxService.MAX_XML_BYTES,
                "embedded XML attachment");
        } catch (FacturxException tooLarge) {
            if (namedAsXml(filename, embeddedFile)) {
                throw tooLarge;
            }
            // An unrelated large attachment (a scan, an archive) is skipped, not fatal.
            return null;
        }
        if (isFacturxXmlAttachment(filename, embeddedFile, bytes)) {
            try {
                XmlSupport.parse(bytes);
                return bytes;
            } catch (FacturxException ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean namedAsXml(String filename, PDEmbeddedFile embeddedFile) {
        return safe(filename).toLowerCase(Locale.ROOT).endsWith(".xml")
            || safe(embeddedFile.getSubtype()).toLowerCase(Locale.ROOT).contains("xml");
    }

    private static boolean isFacturxXmlAttachment(String filename, PDEmbeddedFile embeddedFile, byte[] bytes) {
        String lowerName = safe(filename).toLowerCase(Locale.ROOT);
        String subtype = safe(embeddedFile.getSubtype()).toLowerCase(Locale.ROOT);
        String head = head(bytes);

        boolean xmlAttachment = lowerName.endsWith(".xml")
            || subtype.contains("xml")
            || head.contains("<?xml")
            || head.contains("<rsm:crossindustryinvoice")
            || head.contains("<invoice")
            || head.contains("<creditnote");
        boolean invoiceAttachment = lowerName.equals("factur-x.xml")
            || lowerName.equals("zugferd-invoice.xml")
            || lowerName.equals("xrechnung.xml")
            || head.contains("crossindustryinvoice")
            || head.contains("urn:factur-x")
            || head.contains("urn:zugferd")
            || head.contains("invoice");
        return xmlAttachment && invoiceAttachment;
    }

    private static byte[] bytesFromFileSpecification(COSDictionary fileSpec) throws IOException {
        COSBase embeddedFiles = fileSpec.getDictionaryObject(COSName.EF);
        COSDictionary embeddedFileDictionary = asDictionary(embeddedFiles);
        if (embeddedFileDictionary != null) {
            byte[] bytes = bytesFromStream(embeddedFileDictionary.getDictionaryObject(COSName.F));
            if (bytes != null) {
                return bytes;
            }
            return bytesFromStream(embeddedFileDictionary.getDictionaryObject(UF));
        }
        return bytesFromStream(embeddedFiles);
    }

    private static byte[] bytesFromStream(COSBase base) throws IOException {
        COSBase object = base instanceof COSObject cosObject ? cosObject.getObject() : base;
        if (object instanceof COSStream stream) {
            return BoundedPdfStream.read(stream, FacturxService.MAX_XML_BYTES, "embedded XML attachment");
        }
        return null;
    }


    private static boolean looksLikeXml(byte[] bytes) {
        String value = head(bytes);
        return value.contains("<?xml")
            || value.contains("<rsm:crossindustryinvoice")
            || value.contains("<invoice")
            || value.contains("<creditnote");
    }

    private static String head(byte[] bytes) {
        return XmlSupport.decodePrefix(bytes, 512)
            .toLowerCase(Locale.ROOT);
    }

    static void normalizeAssociatedFacturxFiles(Path pdf) {
        Path normalizedPdf = null;
        try (PDDocument document = Loader.loadPDF(pdf.toAbsolutePath().toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            COSArray existing = asArray(catalog.getDictionaryObject(AF));
            COSArray currentFacturxFiles = currentAssociatedFacturxFileSpecifications(existing);
            if (currentFacturxFiles.size() == 0) {
                currentFacturxFiles = currentFacturxFileSpecifications(document);
                if (currentFacturxFiles.size() == 0) {
                    return;
                }
            }

            COSArray normalized = new COSArray();
            if (existing != null) {
                for (COSBase item : existing) {
                    if (!isFacturxFileSpecification(item)) {
                        normalized.add(item);
                    }
                }
            }
            normalized.addAll(currentFacturxFiles);
            catalog.setItem(AF, normalized);
            Path source = pdf.toAbsolutePath();
            Path parent = source.getParent();
            normalizedPdf = parent == null
                ? Files.createTempFile("facturx-normalize-", ".pdf")
                : Files.createTempFile(parent, ".facturx-normalize-", ".pdf");
            document.save(normalizedPdf.toFile());
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.NORMALIZE_ATTACHMENTS, "Could not normalize Factur-X PDF attachments: " + e.getMessage(), e);
        }
        try {
            replaceFile(normalizedPdf, pdf.toAbsolutePath());
            normalizedPdf = null;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.REPLACE_PDF, "Could not replace normalized Factur-X PDF: " + e.getMessage(), e);
        } finally {
            deleteQuietly(normalizedPdf);
        }
    }

    private static COSArray currentAssociatedFacturxFileSpecifications(COSArray associatedFiles) {
        COSArray current = new COSArray();
        if (associatedFiles == null) {
            return current;
        }

        for (COSBase item : associatedFiles) {
            COSDictionary fileSpec = asDictionary(item);
            if (fileSpec == null || !isFacturxFileSpecification(fileSpec)) {
                continue;
            }
            if (fileSpec.getDictionaryObject(AF_RELATIONSHIP) == null) {
                continue;
            }

            current.clear();
            current.add(item);
        }
        return current;
    }

    private static COSArray currentFacturxFileSpecifications(PDDocument document) throws IOException {
        COSArray current = new COSArray();
        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        PDEmbeddedFilesNameTreeNode embeddedFiles = names.getEmbeddedFiles();
        String relationship = invoiceXmlRelationship(profileKeyFromGuideline(xmpConformanceLevel(pdfXmp(document))));
        collectCurrentFacturxFileSpecifications(embeddedFiles, current, relationship);
        return current;
    }

    private static void collectCurrentFacturxFileSpecifications(
        PDNameTreeNode<PDComplexFileSpecification> tree,
        COSArray current,
        String relationship) throws IOException {
        if (tree == null) {
            return;
        }

        Map<String, PDComplexFileSpecification> files = tree.getNames();
        if (files != null) {
            for (Map.Entry<String, PDComplexFileSpecification> entry : files.entrySet()) {
                PDComplexFileSpecification fileSpec = entry.getValue();
                if (fileSpec != null && isFacturxFileSpecification(entry.getKey(), fileSpec)) {
                    fileSpec.getCOSObject().setName(AF_RELATIONSHIP, relationship);
                    current.add(fileSpec.getCOSObject());
                }
            }
        }

        if (tree.getKids() != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : tree.getKids()) {
                collectCurrentFacturxFileSpecifications(kid, current, relationship);
            }
        }
    }

    static FacturxService.PdfHybridIdentity detectPdfHybridIdentity(Path pdf) {
        try {
            // A file over the source limit is not loaded at all; it has no identity here.
            FacturxService.requireSourceFileWithinLimit(pdf.toAbsolutePath());
        } catch (Exception tooLargeOrMissing) {
            return FacturxService.PdfHybridIdentity.NONE;
        }
        try (PDDocument document = Loader.loadPDF(pdf.toAbsolutePath().toFile())) {
            return detectPdfHybridIdentity(document);
        } catch (Exception ignored) {
            return FacturxService.PdfHybridIdentity.NONE;
        }
    }

    private static FacturxService.PdfHybridIdentity detectPdfHybridIdentity(PDDocument document) throws IOException {
        String xmp = pdfXmp(document);
        String attachmentFilename = hybridAttachmentFilename(document);
        FacturxService.PdfHybridStandard standard = hybridStandardFromXmp(xmp);
        if (standard == FacturxService.PdfHybridStandard.NONE) {
            standard = hybridStandardFromFilename(attachmentFilename);
        }
        String conformanceLevel = xmpConformanceLevel(xmp);
        return new FacturxService.PdfHybridIdentity(standard, profileKeyFromGuideline(conformanceLevel));
    }

    private static String pdfXmp(PDDocument document) throws IOException {
        PDMetadata metadata = document.getDocumentCatalog().getMetadata();
        if (metadata == null) {
            return "";
        }
        return new String(BoundedPdfStream.read(metadata.getCOSObject(), FacturxService.MAX_XML_BYTES,
            "PDF XMP metadata"), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
    }

    private static FacturxService.PdfHybridStandard hybridStandardFromXmp(String xmp) {
        if (xmp.contains("urn:factur-x:pdfa:crossindustrydocument:invoice:1p0#")
            || xmp.contains("factur-x.xml")) {
            return FacturxService.PdfHybridStandard.FACTUR_X;
        }
        if (xmp.contains("urn:zugferd:pdfa:crossindustrydocument:invoice:1p0#")
            || xmp.contains("zugferd-invoice.xml")) {
            return FacturxService.PdfHybridStandard.ZUGFERD;
        }
        if (xmp.contains("xrechnung.xml")) {
            return FacturxService.PdfHybridStandard.XRECHNUNG;
        }
        return FacturxService.PdfHybridStandard.NONE;
    }

    private static String xmpConformanceLevel(String xmp) {
        Matcher matcher = XMP_CONFORMANCE_LEVEL.matcher(xmp);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static String hybridAttachmentFilename(PDDocument document) throws IOException {
        COSArray associatedFiles = asArray(document.getDocumentCatalog().getCOSObject().getDictionaryObject(AF));
        if (associatedFiles != null) {
            for (COSBase item : associatedFiles) {
                COSDictionary fileSpec = asDictionary(item);
                if (fileSpec == null) {
                    continue;
                }
                String filename = firstNonBlank(fileSpec.getString(COSName.F), fileSpec.getString(UF));
                if (hybridStandardFromFilename(filename) != FacturxService.PdfHybridStandard.NONE) {
                    return filename;
                }
            }
        }

        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        return hybridAttachmentFilename(names.getEmbeddedFiles());
    }

    private static String hybridAttachmentFilename(PDNameTreeNode<PDComplexFileSpecification> tree)
        throws IOException {

        if (tree == null) {
            return "";
        }
        Map<String, PDComplexFileSpecification> files = tree.getNames();
        if (files != null) {
            for (Map.Entry<String, PDComplexFileSpecification> entry : files.entrySet()) {
                PDComplexFileSpecification fileSpec = entry.getValue();
                String filename = fileSpec == null
                    ? entry.getKey()
                    : firstNonBlank(fileSpec.getFilename(), fileSpec.getFileUnicode(), entry.getKey());
                if (hybridStandardFromFilename(filename) != FacturxService.PdfHybridStandard.NONE) {
                    return filename;
                }
            }
        }
        if (tree.getKids() != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : tree.getKids()) {
                String filename = hybridAttachmentFilename(kid);
                if (!filename.isBlank()) {
                    return filename;
                }
            }
        }
        return "";
    }

    private static FacturxService.PdfHybridStandard hybridStandardFromFilename(String filename) {
        return switch (safe(filename).toLowerCase(Locale.ROOT)) {
            case "factur-x.xml" -> FacturxService.PdfHybridStandard.FACTUR_X;
            case "zugferd-invoice.xml" -> FacturxService.PdfHybridStandard.ZUGFERD;
            case "xrechnung.xml" -> FacturxService.PdfHybridStandard.XRECHNUNG;
            default -> FacturxService.PdfHybridStandard.NONE;
        };
    }


    static int pdfPageCount(Path pdf) {
        return inspectPdf(pdf).pageCount();
    }

    static FacturxService.PdfInspection inspectPdf(Path pdf) {
        try {
            FacturxService.requireSourceFileWithinLimit(pdf.toAbsolutePath());
        } catch (IOException e) {
            throw new FacturxException(FacturxException.Code.READ_PDF, "Could not read the PDF: " + e.getMessage(), e);
        }
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            int pageCount = document.getNumberOfPages();
            if (pageCount > FacturxService.MAX_PDF_PAGES) {
                throw new FacturxException(FacturxException.Code.PAGE_LIMIT, "PDF exceeds the " + FacturxService.MAX_PDF_PAGES + " page limit.");
            }
            return new FacturxService.PdfInspection(pageCount, detectPdfHybridIdentity(document));
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.PAGE_COUNT, "Could not determine PDF page count: " + e.getMessage(), e);
        }
    }

    private static final Pattern XMP_CONFORMANCE_LEVEL = Pattern.compile(
        "(?is)(?:conformancelevel[^>]*>\\s*|conformancelevel\\s*=\\s*['\"])([^<'\"]+)");
    private static final COSName AF = COSName.getPDFName("AF");
    private static final COSName AF_RELATIONSHIP = COSName.getPDFName("AFRelationship");
    private static final COSName UF = COSName.getPDFName("UF");

    private static void replaceFile(Path temp, Path target) throws Exception {
        AtomicFileSupport.replace(temp, target);
    }

    private static void deleteQuietly(Path path) {
        AtomicFileSupport.deleteQuietly(path);
    }
}

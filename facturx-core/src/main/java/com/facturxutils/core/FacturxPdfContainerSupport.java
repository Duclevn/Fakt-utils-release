package com.facturxutils.core;

import static com.facturxutils.core.FacturxPdfSupport.*;
import com.facturxutils.core.internal.VesRegistries;
import com.helger.kaltblut.core.validate.EHybridRuleSet;

import com.facturxutils.core.internal.XmlSupport;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Calendar;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromA3;
import org.w3c.dom.Document;

final class FacturxPdfContainerSupport {
    static SaveResult overwritePdf(
        FacturxService service, Path sourcePdf, byte[] editedXml, SaveOptions options) {
        SaveOptions saveOptions = saveOptions(options);
        Path source = sourcePdf.toAbsolutePath();
        Path temp = null;
        try {
            // Re-check the source immediately before any export work. The
            // document may have changed since it was opened, and exporters
            // must never receive an over-budget or non-PDF container.
            FacturxService.requireSourceFileWithinLimit(source);
            FacturxPdfInspectionSupport.pdfPageCount(source);

            ValidationReport xmlReport = service.validateXml(editedXml, "edited.xml");
            if (!FacturxService.canProceedWithXmlReport(xmlReport, saveOptions)) {
                throw new FacturxException(FacturxException.Code.XML_VALIDATION, "Cannot save: XML validation failed. " + xmlReport.summary());
            }

            temp = createSaveTempPdf(source);
            boolean exportedWithMustang = false;
            try {
                exportWithMustang(source, temp, editedXml);
                exportedWithMustang = true;
            } catch (Exception mustangFailure) {
                deleteQuietly(temp);
                temp = createSaveTempPdf(source);
                replaceEmbeddedFacturxXml(source, temp, editedXml, mustangFailure);
            }

            ValidationReport postWrite = service.validatePdf(temp);
            if (exportedWithMustang && hasUnreadableEmbeddedXml(postWrite)) {
                Exception invalidMustangOutput = new FacturxException(FacturxException.Code.EMBEDDED_MISSING,
                    "Mustang re-export produced a PDF without readable embedded Factur-X XML. "
                        + validationDetails(postWrite));
                deleteQuietly(temp);
                temp = createSaveTempPdf(source);
                replaceEmbeddedFacturxXml(source, temp, editedXml, invalidMustangOutput);
                postWrite = service.validatePdf(temp);
            } else if (exportedWithMustang && hasBrokenContainerMetadata(postWrite)) {
                // A Mustang export can complete while retaining a malformed
                // source metadata packet. Re-export once from a PDFBox copy
                // with the container metadata removed before giving up.
                deleteQuietly(temp);
                temp = createSaveTempPdf(source);
                exportWithSanitizedSource(source, temp, editedXml);
                postWrite = service.validatePdf(temp);
            }
            if (hasUnconditionalPdfBlockers(postWrite)
                || !FacturxService.canProceedWithXmlReport(postWrite, saveOptions)) {
                String message = "Cannot save: re-embedded PDF is not valid. "
                    + postWrite.summary() + " " + validationDetails(postWrite);
                if (FacturxService.canProceedWithXmlReport(xmlReport, SaveOptions.ALLOW_INVALID_SCHEMATRON)
                    && hasPdfDigitalSignature(source)
                    && isEligibleSignedRecovery(postWrite)) {
                    throw new SignedPdfSaveException(source, postWrite, message);
                }
                throw new FacturxException(FacturxException.Code.PDF_VALIDATION, message);
            }

            replaceFile(temp, source);
            temp = null;
            return new SaveResult(source, postWrite);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.OVERWRITE_PDF, "Could not overwrite Factur-X PDF: " + e.getMessage(), e);
        } finally {
            deleteQuietly(temp);
        }
    }

    static Path createSaveTempPdf(Path source) throws IOException {
        return createSiblingTempFile(source.toAbsolutePath().getParent(), ".facturx-save-", ".pdf");
    }

    private static boolean hasUnreadableEmbeddedXml(ValidationReport report) {
        return report.issues().stream().anyMatch(issue ->
            issue.blocking() && "PDF-XML".equals(issue.code()));
    }

    private static boolean hasBrokenContainerMetadata(ValidationReport report) {
        return report.issues().stream().anyMatch(issue ->
            isRepairableContainerFinding(issue));
    }

    /**
     * Returns whether a staged Mustang export should be retried from a source
     * PDF with its container metadata removed.  Kaltblut can report several
     * concrete BR-HYBRID and veraPDF rule IDs for the same recoverable source
     * metadata problem (for example, a missing output intent can produce a
     * PDF/A rule rather than BR-HYBRID-03).  Keep the retry limited to those
     * structured container layers and never classify a signature digest
     * finding as metadata repair.
     */
    static boolean isRepairableContainerFinding(ValidationIssue issue) {
        if (issue == null
            || !issue.blocking()
            || issue.layer() != ValidationLayer.KALTBLUT
            || signatureRuleCode(issue.code(), issue.location())) {
            return false;
        }
        String artefact = safe(issue.artefact()).toUpperCase(Locale.ROOT);
        String code = safe(issue.code()).toUpperCase(Locale.ROOT);
        return artefact.startsWith("KALTBLUT BR-HYBRID")
            || artefact.startsWith("KALTBLUT VERAPDF PDF/A")
            || code.startsWith("BR-HYBRID-")
            || code.startsWith("VERAPDF-");
    }

    private static SaveOptions saveOptions(SaveOptions options) {
        return options == null ? SaveOptions.STRICT : options;
    }

    /**
     * Returns whether a post-write report contains only the findings that an
     * explicit unsigned-copy recovery can address: at least one recognized
     * PDF signature failure, plus optional SVRL/Schematron business-rule
     * findings. Any independent PDF/container, XML syntax/schema, or parser
     * blocker makes the recovery ineligible.
     */
    static boolean isEligibleSignedRecovery(ValidationReport report) {
        boolean signatureFailure = false;
        for (ValidationIssue issue : report.issues()) {
            if (!issue.blocking()) {
                continue;
            }
            if (issue.layer() == ValidationLayer.KALTBLUT
                && signatureRuleCode(issue.code(), issue.location())) {
                signatureFailure = true;
                continue;
            }
            if (FacturxService.isSchematronFinding(report, issue)) {
                continue;
            }
            return false;
        }
        return signatureFailure;
    }

    private static boolean signatureRuleCode(String code, String location) {
        String normalized = safe(code).toUpperCase(Locale.ROOT);
        String objectPath = safe(location).toUpperCase(Locale.ROOT);
        // veraPDF 6.4.3-1 is the PDF/A signature digest rule. Keep the
        // semantic aliases for alternate Kaltblut/veraPDF adapters, but do not
        // classify a failure from free-form localized text alone. A generic
        // veraPDF adapter code is accepted only with a structured AcroForm
        // object path.
        return normalized.contains("6.4.3")
            || normalized.contains("SIGNATURE")
            || normalized.contains("DOCMDP")
            || normalized.contains("FIELDMDP")
            || (normalized.startsWith("VERAPDF-")
                && objectPath.contains("ACROFORM")
                && objectPath.contains("FORMFIELD"));
    }

    private static boolean hasUnconditionalPdfBlockers(ValidationReport report) {
        return report.issues().stream().anyMatch(issue -> {
            if (!issue.blocking()) {
                return false;
            }
            String code = safe(issue.code());
            return issue.layer() == ValidationLayer.KALTBLUT
                || "PDF-XML".equals(code)
                || "XML-MALFORMED".equals(code)
                || "XML-LIMIT".equals(code)
                || code.startsWith("VERAPDF-");
        });
    }

    private static void exportWithMustang(Path source, Path output, byte[] editedXml) throws Exception {
        try {
            exportWithMustangSource(source, output, editedXml);
        } catch (Exception directFailure) {
            // Mustang can reject a malformed, non-empty XMP packet before it
            // gets a chance to replace it. Retry from a PDFBox copy with the
            // container metadata removed so Mustang can rebuild the packet,
            // output intent, trailer ID, and associated-file metadata from
            // scratch. The staged result is still validated by overwritePdf.
            Path sanitized = createSiblingTempFile(
                source.toAbsolutePath().getParent(), ".facturx-repair-source-", ".pdf");
            try {
                stripContainerMetadata(source, sanitized);
                exportWithMustangSource(sanitized, output, editedXml);
            } catch (Exception retryFailure) {
                retryFailure.addSuppressed(directFailure);
                throw retryFailure;
            } finally {
                deleteQuietly(sanitized);
            }
        }
    }

    /**
     * Creates a separate unsigned Factur-X PDF for test or diagnostic use.
     *
     * <p>The source is copied to a staging file first. Signature fields,
     * widgets, and signature-related catalog permissions are removed only from
     * that staging copy, after which the ordinary PDF re-embedding and
     * validation pipeline is reused. The source is never a valid target for
     * this operation.</p>
     */
    static SaveResult saveUnsignedFacturxCopy(
        FacturxService service,
        Path sourcePdf,
        byte[] editedXml,
        Path outputPdf) {
        return saveUnsignedFacturxCopy(
            service,
            sourcePdf,
            editedXml,
            outputPdf,
            SaveOptions.ALLOW_INVALID_SCHEMATRON);
    }

    /**
     * Variant allowing callers to choose strict XML or the narrow
     * Schematron-only bypass policy. The historical all-invalid XML option is
     * intentionally narrowed here so syntax and XML-schema blockers cannot be
     * bypassed while making an unsigned copy.
     */
    static SaveResult saveUnsignedFacturxCopy(
        FacturxService service,
        Path sourcePdf,
        byte[] editedXml,
        Path outputPdf,
        SaveOptions options) {

        Path source = sourcePdf.toAbsolutePath().normalize();
        Path target = outputPdf.toAbsolutePath().normalize();
        if (!isPdf(source)) {
            throw new FacturxException(FacturxException.Code.RECOVERY_SOURCE, "Unsigned test-copy recovery requires a Factur-X PDF source.");
        }
        try {
            // Before anything loads the PDF.
            FacturxService.requireSourceFileWithinLimit(source);
        } catch (IOException e) {
            throw new FacturxException(FacturxException.Code.READ_SIGNED, "Could not read the signed PDF: " + e.getMessage(), e);
        }
        if (FacturxPdfInspectionSupport.detectPdfHybridIdentity(source).standard()
            != FacturxService.PdfHybridStandard.FACTUR_X) {
            throw new FacturxException(FacturxException.Code.RECOVERY_FORMAT,
                "Unsigned test-copy recovery is available only for a Factur-X hybrid PDF.");
        }
        if (samePath(source, target)) {
            throw new FacturxException(FacturxException.Code.RECOVERY_TARGET,
                "Unsigned test-copy recovery writes a separate PDF and cannot overwrite the signed source.");
        }
        try {
            FacturxService.requireSourceFileWithinLimit(source);
            if (!hasPdfDigitalSignature(source)) {
                throw new FacturxException(FacturxException.Code.RECOVERY_UNSIGNED,
                    "Unsigned test-copy recovery is available only for a digitally signed Factur-X PDF.");
            }
            Path parent = target.getParent();
            if (parent == null) {
                throw new FacturxException(FacturxException.Code.NO_PARENT, "The selected output path has no parent directory.");
            }
            Files.createDirectories(parent);

            SaveOptions requested = saveOptions(options);
            SaveOptions effective = requested.allowInvalidXml()
                ? SaveOptions.ALLOW_INVALID_SCHEMATRON
                : requested;
            Path staged = Files.createTempFile(parent, ".facturx-invalid-source-", ".pdf");
            Path unsigned = null;
            try {
                unsigned = Files.createTempFile(parent, ".facturx-invalid-unsigned-", ".pdf");
                Files.copy(source, staged, StandardCopyOption.REPLACE_EXISTING);
                stripPdfSignatures(staged, unsigned);
                replaceFile(unsigned, staged);
                SaveResult stagedResult = overwritePdf(service, staged, editedXml, effective);
                replaceFile(staged, target);
                return new SaveResult(target, stagedResult.validationReport());
            } finally {
                deleteQuietly(staged);
                if (unsigned != null) {
                    deleteQuietly(unsigned);
                }
            }
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.SAVE_UNSIGNED, "Could not save unsigned Factur-X test copy: " + e.getMessage(), e);
        }
    }

    /**
     * Returns whether a PDF carries a digital signature field or signature
     * permissions dictionary. This is intentionally based on the PDF object
     * model rather than validator message text.
     */
    static boolean hasPdfDigitalSignature(Path pdf) {
        return hasPdfDigitalSignaturePath(pdf);
    }

    private static boolean hasPdfDigitalSignaturePath(Path pdf) {
        try (PDDocument document = Loader.loadPDF(pdf.toAbsolutePath().toFile())) {
            return hasDigitalSignature(document);
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.INSPECT_SIGNATURES, "Could not inspect PDF signatures: " + e.getMessage(), e);
        }
    }

    private static void exportWithSanitizedSource(Path source, Path output, byte[] editedXml) throws Exception {
        Path sanitized = createSiblingTempFile(
            source.toAbsolutePath().getParent(), ".facturx-repair-source-", ".pdf");
        try {
            stripContainerMetadata(source, sanitized);
            exportWithMustangSource(sanitized, output, editedXml);
        } finally {
            deleteQuietly(sanitized);
        }
    }

    private static void exportWithMustangSource(Path source, Path output, byte[] editedXml) throws Exception {
        try (ZUGFeRDExporterFromA3 exporter = new ZUGFeRDExporterFromA3()) {
            exporter.load(source.toString())
                .setProfile(mustangProfile(editedXml));
            // Before setXML, which writes the metadata.
            setXRechnungVersion(exporter, editedXml);
            exporter.setXML(editedXml)
                .export(output.toString());
        }
        FacturxPdfInspectionSupport.normalizeAssociatedFacturxFiles(output);
    }

    /**
     * A new Factur-X PDF: {@code pdf}, which was drawn from {@code xml} and is not PDF/A itself,
     * with {@code xml} attached by Mustang. Mustang adds the PDF/A-3 identification, the sRGB
     * output intent and the Factur-X metadata; the same normalisation as a save follows. The PDF
     * passes through a temporary file only for that normalisation, in {@code stagingDirectory}
     * (or the system temporary directory when it is null).
     */
    static byte[] createFacturxFromRenderedPdf(byte[] pdf, byte[] xml, Path stagingDirectory) {
        Path staged = null;
        try {
            staged = stagingDirectory == null
                ? Files.createTempFile("peppol-utils-facturx-", ".pdf")
                : Files.createTempFile(stagingDirectory, ".peppol-utils-facturx-", ".pdf");
            try (ZUGFeRDExporterFromA3 exporter = new ZUGFeRDExporterFromA3()) {
                exporter.ignorePDFAErrors()
                    .load(pdf)
                    .setProfile(mustangProfile(xml));
                // Before setXML, which writes the metadata.
                setXRechnungVersion(exporter, xml);
                exporter.setXML(xml)
                    .export(staged.toString());
            }
            FacturxPdfInspectionSupport.normalizeAssociatedFacturxFiles(staged);
            return Files.readAllBytes(staged);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.BUILD_PDF, "Could not build the Factur-X PDF: " + e.getMessage(), e);
        } finally {
            if (staged != null) {
                deleteQuietly(staged);
            }
        }
    }

    private static void stripContainerMetadata(Path source, Path output) throws IOException {
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            catalog.removeItem(COSName.METADATA);
            catalog.removeItem(COSName.OUTPUT_INTENTS);
            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);
            document.save(output.toFile());
        }
    }

    private static void stripPdfSignatures(Path source, Path output) throws IOException {
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            COSDictionary acroForm = asDictionary(catalog.getDictionaryObject(COSName.getPDFName("AcroForm")));
            Set<COSDictionary> signatures = Collections.newSetFromMap(new IdentityHashMap<>());
            if (acroForm != null) {
                collectSignatureFields(
                    acroForm.getDictionaryObject(COSName.getPDFName("Fields")),
                    signatures,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
            }
            // Remove widgets while the original parent/kids graph is still
            // intact. A widget can inherit /FT and /V from a parent field that
            // is not itself the signature leaf.
            stripSignatureAnnotations(document, signatures);
            if (acroForm != null && !signatures.isEmpty()) {
                COSArray fields = filterSignatureFields(
                    asArray(acroForm.getDictionaryObject(COSName.getPDFName("Fields"))), signatures);
                if (fields == null || fields.size() == 0) {
                    catalog.removeItem(COSName.getPDFName("AcroForm"));
                } else {
                    acroForm.setItem(COSName.getPDFName("Fields"), fields);
                    acroForm.removeItem(COSName.getPDFName("SigFlags"));
                    removeSignatureReferences(acroForm, COSName.getPDFName("CO"), signatures);
                }
            }

            COSDictionary permissions = asDictionary(catalog.getDictionaryObject(COSName.getPDFName("Perms")));
            if (permissions != null) {
                // The catalog-level permissions dictionary is signature state
                // for the supported PDF signature forms. Remove the complete
                // dictionary from the explicit unsigned test copy rather than
                // risk retaining an indirect DocMDP/FieldMDP reference.
                catalog.removeItem(COSName.getPDFName("Perms"));
            }
            document.save(output.toFile());
        }
        if (hasPdfDigitalSignaturePath(output)) {
            throw new FacturxException(FacturxException.Code.REMOVE_SIGNATURES,
                "Could not remove all PDF signature fields from the unsigned Factur-X test copy.");
        }
    }

    private static COSArray filterSignatureFields(COSArray fields, Set<COSDictionary> signatures) {
        if (fields == null) {
            return null;
        }
        COSArray retained = new COSArray();
        for (COSBase item : fields) {
            COSDictionary field = asDictionary(item);
            if (field == null || signatures.contains(field) || isSignatureField(field)) {
                continue;
            }
            COSArray kids = asArray(field.getDictionaryObject(COSName.getPDFName("Kids")));
            if (kids != null) {
                COSArray filteredKids = filterSignatureFields(kids, signatures);
                if (filteredKids == null || filteredKids.size() == 0) {
                    // A non-signature parent that only contained signature
                    // widgets is itself part of the signature field tree and
                    // should not be retained as an empty AcroForm field.
                    if (field.getDictionaryObject(COSName.getPDFName("FT")) == null
                        && field.getDictionaryObject(COSName.getPDFName("V")) == null) {
                        continue;
                    }
                    field.removeItem(COSName.getPDFName("Kids"));
                } else {
                    field.setItem(COSName.getPDFName("Kids"), filteredKids);
                }
            }
            retained.add(item);
        }
        return retained;
    }

    private static void removeSignatureReferences(
        COSDictionary dictionary,
        COSName key,
        Set<COSDictionary> signatures) {

        COSArray references = asArray(dictionary.getDictionaryObject(key));
        if (references == null) {
            return;
        }
        COSArray retained = new COSArray();
        for (COSBase item : references) {
            if (!signatures.contains(asDictionary(item))) {
                retained.add(item);
            }
        }
        if (retained.size() == 0) {
            dictionary.removeItem(key);
        } else {
            dictionary.setItem(key, retained);
        }
    }

    private static void stripSignatureAnnotations(PDDocument document, Set<COSDictionary> signatures) {
        for (PDPage page : document.getPages()) {
            COSDictionary pageDictionary = page.getCOSObject();
            COSArray annotations = asArray(pageDictionary.getDictionaryObject(COSName.getPDFName("Annots")));
            if (annotations == null) {
                continue;
            }
            COSArray retained = new COSArray();
            for (COSBase item : annotations) {
                COSDictionary annotation = asDictionary(item);
                if (annotation == null || isSignatureWidget(annotation, signatures)) {
                    if (annotation == null) {
                        retained.add(item);
                    }
                    continue;
                }
                retained.add(item);
            }
            if (retained.size() == 0) {
                pageDictionary.removeItem(COSName.getPDFName("Annots"));
            } else {
                pageDictionary.setItem(COSName.getPDFName("Annots"), retained);
            }
        }
    }

    private static boolean isSignatureWidget(COSDictionary annotation, Set<COSDictionary> signatures) {
        if (signatures.contains(annotation) || isSignatureField(annotation)) {
            return true;
        }
        COSDictionary parent = asDictionary(annotation.getDictionaryObject(COSName.getPDFName("Parent")));
        return parent != null
            && (signatures.contains(parent) || containsSignatureField(parent));
    }

    private static boolean containsSignatureField(COSDictionary field) {
        return containsSignatureField(field, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static boolean containsSignatureField(
        COSDictionary field,
        Set<COSDictionary> visited) {

        if (field == null || !visited.add(field)) {
            return false;
        }
        if (isSignatureField(field)) {
            return true;
        }
        COSArray kids = asArray(field.getDictionaryObject(COSName.getPDFName("Kids")));
        if (kids == null) {
            return false;
        }
        for (COSBase kid : kids) {
            if (containsSignatureField(asDictionary(kid), visited)) {
                return true;
            }
        }
        return false;
    }

    private static void replaceEmbeddedFacturxXml(
        Path sourcePdf,
        Path outputPdf,
        byte[] editedXml,
        Exception mustangFailure) {

        try (PDDocument document = Loader.loadPDF(sourcePdf.toFile())) {
            int replacementCount = replaceFacturxXmlAttachments(document, editedXml);
            if (replacementCount == 0) {
                throw new FacturxException(FacturxException.Code.NO_ATTACHMENT, "No replaceable Factur-X XML attachment was found in the PDF.");
            }
            document.save(outputPdf.toFile());
        } catch (FacturxException e) {
            e.addSuppressed(mustangFailure);
            throw e;
        } catch (Exception e) {
            FacturxException fallbackFailure = new FacturxException(FacturxException.Code.REEXPORT,
                "Mustang re-export failed (" + mustangFailure.getMessage()
                    + "), and direct XML attachment replacement also failed: " + e.getMessage(),
                e);
            fallbackFailure.addSuppressed(mustangFailure);
            throw fallbackFailure;
        }
    }

    private static int replaceFacturxXmlAttachments(PDDocument document, byte[] editedXml) throws IOException {
        Set<COSDictionary> replaced = Collections.newSetFromMap(new IdentityHashMap<>());
        int replacementCount = 0;

        COSArray associatedFiles = asArray(document.getDocumentCatalog().getCOSObject().getDictionaryObject(AF));
        if (associatedFiles != null) {
            for (COSBase item : associatedFiles) {
                COSDictionary fileSpec = asDictionary(item);
                if (fileSpec != null && isFacturxFileSpecification(fileSpec) && replaced.add(fileSpec)) {
                    replaceEmbeddedXmlInFileSpecification(document, fileSpec, editedXml);
                    replacementCount++;
                }
            }
        }

        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        replacementCount += replaceFacturxXmlAttachments(names.getEmbeddedFiles(), document, editedXml, replaced);
        return replacementCount;
    }

    private static int replaceFacturxXmlAttachments(
        PDNameTreeNode<PDComplexFileSpecification> tree,
        PDDocument document,
        byte[] editedXml,
        Set<COSDictionary> replaced) throws IOException {

        if (tree == null) {
            return 0;
        }

        int replacementCount = 0;
        Map<String, PDComplexFileSpecification> files = tree.getNames();
        if (files != null) {
            for (Map.Entry<String, PDComplexFileSpecification> entry : files.entrySet()) {
                PDComplexFileSpecification fileSpec = entry.getValue();
                if (fileSpec != null
                    && isFacturxFileSpecification(entry.getKey(), fileSpec)
                    && replaced.add(fileSpec.getCOSObject())) {
                    replaceEmbeddedXmlInFileSpecification(document, fileSpec.getCOSObject(), editedXml);
                    replacementCount++;
                }
            }
        }

        if (tree.getKids() != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : tree.getKids()) {
                replacementCount += replaceFacturxXmlAttachments(kid, document, editedXml, replaced);
            }
        }
        return replacementCount;
    }

    private static void replaceEmbeddedXmlInFileSpecification(
        PDDocument document,
        COSDictionary fileSpec,
        byte[] editedXml) throws IOException {

        PDComplexFileSpecification specification = new PDComplexFileSpecification(fileSpec);
        String filename = firstNonBlank(
            specification.getFilename(),
            specification.getFileUnicode(),
            fileSpec.getString(COSName.F),
            fileSpec.getString(UF),
            "factur-x.xml");

        if (safe(fileSpec.getString(COSName.F)).isBlank()) {
            specification.setFile(filename);
        }
        if (safe(fileSpec.getString(UF)).isBlank()) {
            specification.setFileUnicode(filename);
        }
        // The relationship the edited XML's profile needs (BR-HYBRID-11), whatever the PDF had before.
        fileSpec.setName(AF_RELATIONSHIP, invoiceXmlRelationship(profileKey(editedXml)));

        PDEmbeddedFile embeddedFile = embeddedXmlFile(document, editedXml);
        specification.setEmbeddedFile(embeddedFile);
        specification.setEmbeddedFileUnicode(embeddedFile);
    }

    private static PDEmbeddedFile embeddedXmlFile(PDDocument document, byte[] editedXml) throws IOException {
        try (ByteArrayInputStream input = new ByteArrayInputStream(editedXml)) {
            PDEmbeddedFile embeddedFile = new PDEmbeddedFile(document, input);
            Calendar now = Calendar.getInstance();
            embeddedFile.setSubtype("text/xml");
            embeddedFile.setSize(editedXml.length);
            embeddedFile.setCreationDate(now);
            embeddedFile.setModDate(now);
            return embeddedFile;
        }
    }

    private static final COSName AF = COSName.getPDFName("AF");
    private static final COSName AF_RELATIONSHIP = COSName.getPDFName("AFRelationship");
    private static final COSName UF = COSName.getPDFName("UF");

    private static Path createSiblingTempFile(Path parent, String prefix, String suffix) throws IOException {
        return parent == null
            ? Files.createTempFile(prefix, suffix)
            : Files.createTempFile(parent, prefix, suffix);
    }

    private static void replaceFile(Path temp, Path target) throws Exception {
        AtomicFileSupport.replace(temp, target);
    }

    private static void deleteQuietly(Path path) {
        AtomicFileSupport.deleteQuietly(path);
    }

    private static boolean isPdf(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private static boolean samePath(Path first, Path second) {
        if (first.equals(second)) {
            return true;
        }
        if (!Files.exists(first) || !Files.exists(second)) {
            return false;
        }
        try {
            return Files.isSameFile(first, second);
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }

    private static final Pattern XRECHNUNG_VERSION = Pattern.compile("xrechnung_(\\d+\\.\\d+)");

    /**
     * From ZUGFeRD 2.6 (2027-01-04) the XRECHNUNG profile names the XRechnung version in fx:Version
     * ("3.0" for XRechnung 3.0.x, chapter 7.7). Before that day the rules in force want the Factur-X
     * "1.0" that Mustang writes (BR-HYBRID-10).
     */
    private static void setXRechnungVersion(ZUGFeRDExporterFromA3 exporter, byte[] xml) {
        if (!"xrechnung".equals(profileKey(xml))
            || !EHybridRuleSet.getForDate(VesRegistries.referenceDate()).isAtLeast(EHybridRuleSet.ZUGFERD_2_6)) {
            return;
        }
        Matcher version = XRECHNUNG_VERSION.matcher(summarizeGuideline(xml).toLowerCase(Locale.ROOT));
        if (version.find()) {
            exporter.setXRechnungSpecificVersion(version.group(1));
        }
    }

    /** The Factur-X profile key of the XML's guideline, or "" when it names none. */
    private static String profileKey(byte[] xml) {
        try {
            return profileKeyFromGuideline(summarizeGuideline(xml));
        } catch (FacturxException ignored) {
            return "";
        }
    }

    private static String mustangProfile(byte[] xml) {
        // No guideline: the EN 16931 default below applies.
        return switch (profileKey(xml)) {
            case "xrechnung" -> "XRECHNUNG";
            case "minimum" -> "MINIMUM";
            case "basicwl" -> "BASICWL";
            case "basic" -> "BASIC";
            case "extended" -> "EXTENDED";
            default -> "EN16931";
        };
    }

    private static String summarizeGuideline(byte[] xml) {
        Document doc = XmlSupport.parse(xml);
        for (String expression : new String[] {
            "string(//*[local-name()='GuidelineSpecifiedDocumentContextParameter']/*[local-name()='ID'])",
            "string(/*[local-name()='Invoice']/*[local-name()='CustomizationID'])",
            "string(/*[local-name()='CreditNote']/*[local-name()='CustomizationID'])"}) {
            String value = XmlSupport.text(doc, expression);
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static String validationDetails(ValidationReport report) {
        StringBuilder details = new StringBuilder();
        for (ValidationIssue issue : report.issues()) {
            if (!issue.blocking()) {
                continue;
            }
            if (!details.isEmpty()) {
                details.append("; ");
            }
            details.append(issue.layer()).append(" ").append(issue.code()).append(": ").append(issue.message());
            if (!issue.location().isBlank()) {
                details.append(" (").append(issue.location()).append(")");
            }
            if (!issue.artefact().isBlank()) {
                details.append(" [").append(issue.artefact()).append("]");
            }
            ValidationIssueDetails issueDetails = report.detailsFor(issue);
            if (!issueDetails.test().isBlank()) {
                details.append(" test=").append(issueDetails.test());
            }
            if (!issueDetails.role().isBlank()) {
                details.append(" role=").append(issueDetails.role());
            }
        }
        return details.toString();
    }
}

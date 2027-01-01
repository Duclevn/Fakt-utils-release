package com.facturxutils.core;

import com.facturxutils.core.internal.EbInterfaceWriter;
import com.facturxutils.core.internal.FatturaPaWriter;
import com.facturxutils.core.internal.KsefWriter;
import com.facturxutils.core.internal.TestInvoiceWriter;
import com.facturxutils.core.internal.XmlAnonymizationSupport;
import com.facturxutils.core.internal.XmlSupport;
import com.facturxutils.core.internal.XmlVisualizationSupport;
import com.helger.ddd.DocumentDetails;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.w3c.dom.Document;

public class FacturxService {
    static final long MAX_SOURCE_FILE_BYTES = 100L * 1024 * 1024;
    static final long MAX_XML_BYTES = 10L * 1024 * 1024;
    static final int MAX_PDF_PAGES = 1_000;
    // These dependency graphs are expensive to initialize and are not needed by
    // an empty workbench. Keep each one behind the operation that first uses it.
    private volatile XmlVisualizationSupport visualizationSupport;
    private final Locale pageLanguage;

    public FacturxService() {
        this(Locale.ENGLISH);
    }

    /**
     * @param pageLanguage the language of the invoice pages this service draws, those of a new hybrid PDF included:
     *     English, French, German, Spanish or Dutch. Any other language gives English pages. Values of the invoice
     *     keep their own language.
     */
    public FacturxService(Locale pageLanguage) {
        this.pageLanguage = pageLanguage;
    }

    public FacturxDocument open(Path invoice) {
        return FacturxXmlSupport.open(this, invoice, true);
    }

    public FacturxDocument openWithoutValidation(Path invoice) {
        return FacturxXmlSupport.open(this, invoice, false);
    }

    /**
     * Opens a standalone XML invoice without validation and returns the editor
     * analysis of the same parse, so callers that need both avoid a second parse.
     */
    public OpenedXmlInvoice openXmlWithAnalysis(Path invoice) {
        return FacturxXmlSupport.openXmlWithAnalysis(invoice);
    }

    public SaveResult saveInvoice(FacturxDocument document, byte[] editedXml) {
        return saveInvoice(document, editedXml, SaveOptions.STRICT);
    }

    public SaveResult saveInvoice(FacturxDocument document, byte[] editedXml, SaveOptions options) {
        if (document == null) {
            throw new FacturxException(FacturxException.Code.NO_INVOICE, "No invoice is open.");
        }
        if (document.sourceType() == InvoiceSourceType.PDF) {
            return overwritePdf(document.sourcePath(), editedXml, options);
        }
        return overwriteXml(document.sourcePath(), editedXml, options);
    }

    public SaveResult overwritePdf(Path sourcePdf, byte[] editedXml) {
        return overwritePdf(sourcePdf, editedXml, SaveOptions.STRICT);
    }

    public SaveResult overwritePdf(Path sourcePdf, byte[] editedXml, SaveOptions options) {
        return FacturxPdfContainerSupport.overwritePdf(this, sourcePdf, editedXml, options);
    }

    public SaveResult saveUnsignedFacturxCopy(Path sourcePdf, byte[] editedXml, Path outputPdf) {
        return FacturxPdfContainerSupport.saveUnsignedFacturxCopy(this, sourcePdf, editedXml, outputPdf);
    }

    public SaveResult saveUnsignedFacturxCopy(
        Path sourcePdf, byte[] editedXml, Path outputPdf, SaveOptions options) {
        return FacturxPdfContainerSupport.saveUnsignedFacturxCopy(
            this, sourcePdf, editedXml, outputPdf, options);
    }

    public boolean hasPdfDigitalSignature(Path pdf) {
        return FacturxPdfContainerSupport.hasPdfDigitalSignature(pdf);
    }

    public SaveResult overwriteXml(Path sourceXml, byte[] editedXml) {
        return FacturxXmlSupport.overwriteXml(this, sourceXml, editedXml);
    }

    public SaveResult overwriteXml(Path sourceXml, byte[] editedXml, SaveOptions options) {
        return FacturxXmlSupport.overwriteXml(this, sourceXml, editedXml, options);
    }

    /**
     * Strictly saves XML like {@link #overwriteXml(Path, byte[], SaveOptions)},
     * but obtains the validation report from {@code validator}. The validator
     * receives a copy of exactly the bytes that are written.
     */
    public SaveResult overwriteXml(Path targetXml, byte[] editedXml, SaveOptions options, XmlSaveValidator validator) {
        return FacturxXmlSupport.overwriteXml(targetXml, editedXml, options, validator);
    }

    public SaveResult saveXml(Path outputXml, byte[] xml, SaveOptions options, ValidationProfile profile) {
        return FacturxXmlSupport.saveXml(this, outputXml, xml, options, profile);
    }

    public SaveResult saveXmlWithoutValidation(Path outputXml, byte[] xml) {
        return FacturxXmlSupport.saveXmlWithoutValidation(outputXml, xml);
    }

    /**
     * Reads a standalone invoice XML file after applying the same input budget used by the workbench.
     */
    public byte[] readXmlFile(Path sourceXml) {
        return FacturxXmlSupport.readXmlFile(sourceXml);
    }

    static void writeFully(WritableByteChannel channel, ByteBuffer buffer) throws IOException {
        AtomicFileSupport.writeFully(channel, buffer);
    }

    /** An invoice file to read: a regular file of at most {@link #MAX_SOURCE_FILE_BYTES}. */
    static void requireSourceFileWithinLimit(Path source) throws IOException {
        if (!Files.isRegularFile(source)) {
            throw new FacturxException(FacturxException.Code.FILE_MISSING, "Invoice file does not exist or is not a regular file: " + source);
        }
        if (Files.size(source) > MAX_SOURCE_FILE_BYTES) {
            throw new FacturxException(FacturxException.Code.SOURCE_LIMIT, "Invoice file exceeds the " + MAX_SOURCE_FILE_BYTES / (1024 * 1024) + " MiB limit.");
        }
    }

    /**
     * The strict save's decision on a report of the XML: it passes without blocking findings, and with them
     * only when the options allow invalid XML, or allow failed Schematron assertions and nothing else blocks.
     */
    static boolean canProceedWithXmlReport(ValidationReport report, SaveOptions options) {
        SaveOptions saveOptions = options == null ? SaveOptions.STRICT : options;
        if (!report.hasBlockingErrors() || saveOptions.allowInvalidXml()) {
            return true;
        }
        return saveOptions.allowInvalidSchematron() && report.issues().stream()
            .filter(ValidationIssue::blocking)
            .allMatch(issue -> isSchematronFinding(report, issue));
    }

    /**
     * Whether a finding is a failed Schematron assertion: SVRL findings carry the assertion in test(); XSD,
     * parser, DDD and phive execution failures do not, so the decision never depends on localized messages.
     */
    static boolean isSchematronFinding(ValidationReport report, ValidationIssue issue) {
        return !report.detailsFor(issue).test().isBlank();
    }

    static void requireXmlWithinLimit(byte[] xml) {
        if (xml == null) {
            throw new FacturxException(FacturxException.Code.XML_REQUIRED, "XML content is required.");
        }
        if (xml.length > MAX_XML_BYTES) {
            throw new FacturxException(FacturxException.Code.XML_LIMIT, "XML content exceeds the " + MAX_XML_BYTES / (1024 * 1024) + " MiB limit.");
        }
    }

    public byte[] extractPrimaryXml(Path pdf) {
        return FacturxPdfInspectionSupport.extractPrimaryXml(pdf);
    }

    public InvoiceSummary summarize(byte[] xml) {
        return FacturxXmlSupport.summarize(xml);
    }

    public InvoiceSummary summarize(byte[] xml, Path source) {
        return FacturxXmlSupport.summarize(xml, source);
    }

    public XmlInvoiceAnalysis analyzeXml(byte[] xml) {
        return FacturxXmlSupport.analyzeXml(xml);
    }

    public ValidationReport validatePdf(Path pdf) {
        return FacturxValidationSupport.validatePdf(pdf);
    }

    /** Validates a PDF whose inspection and XML the caller already holds: nothing is read twice. */
    ValidationReport validatePdf(Path pdf, PdfInspection inspection, byte[] xml) {
        return FacturxValidationSupport.validatePdf(pdf, ValidationProfile.DEFAULT, "", inspection, xml);
    }

    public ValidationReport validatePdf(Path pdf, ValidationProfile profile) {
        return FacturxValidationSupport.validatePdf(pdf, profile);
    }

    /**
     * Validates with {@code ruleSetVersion} of the detected rule set instead of its newest
     * version, when not blank; see {@link RuleSetVersions}. Under the France CTC profile it is a release of the
     * France CTC rule set, and the first layer runs its default version.
     */
    public ValidationReport validatePdf(Path pdf, ValidationProfile profile, String ruleSetVersion) {
        return FacturxValidationSupport.validatePdf(pdf, profile, ruleSetVersion);
    }

    public ValidationReport validateXml(byte[] xml, String systemId) {
        return FacturxValidationSupport.validateXml(xml, systemId);
    }

    public ValidationReport validateXmlWithFacturxFormat(byte[] xml, String systemId, ValidationProfile profile) {
        return FacturxValidationSupport.validateXmlWithFacturxFormat(xml, systemId, profile);
    }

    public ValidationReport validateXmlWithFacturxFormat(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile) {
        return FacturxValidationSupport.validateXmlWithFacturxFormat(xml, systemId, sourcePdf, profile);
    }

    /** As {@link #validatePdf(Path, ValidationProfile, String)}, for XML that may come from a Factur-X PDF. */
    public ValidationReport validateXmlWithFacturxFormat(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile,
        String ruleSetVersion) {
        return FacturxValidationSupport.validateXmlWithFacturxFormat(xml, systemId, sourcePdf, profile,
            ruleSetVersion);
    }

    public ValidationReport validateXml(byte[] xml, String systemId, ValidationProfile profile) {
        return FacturxValidationSupport.validateXml(xml, systemId, profile);
    }

    /** As {@link #validatePdf(Path, ValidationProfile, String)}, for standalone XML. */
    public ValidationReport validateXml(byte[] xml, String systemId, ValidationProfile profile, String ruleSetVersion) {
        return FacturxValidationSupport.validateXml(xml, systemId, profile, ruleSetVersion);
    }

    public String prettyPrintXml(byte[] xml) {
        return FacturxXmlSupport.prettyPrintXml(xml);
    }

    /** A FatturaPA file may hold several invoices, which then follow each other in one PDF. */
    private byte[] drawNationalFormat(NationalFormat format, Document document, boolean namesProgram) throws IOException {
        List<byte[]> documents = format.pages(document.getDocumentElement(), pageLanguage).stream()
            .map(page -> visualizationSupport().render(page.invoice(), page.labels(), pageLanguage, namesProgram)).toList();
        if (documents.size() < 2) {
            return documents.isEmpty() ? null : documents.getFirst();
        }
        PDFMergerUtility merger = new PDFMergerUtility();
        documents.forEach(pdf -> merger.addSource(new RandomAccessReadBuffer(pdf)));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        merger.setDestinationStream(output);
        merger.mergeDocuments(IOUtils.createMemoryOnlyStreamCache());
        return output.toByteArray();
    }

    /**
     * A readable PDF drawn from a CII, ebInterface, FatturaPA or KSeF invoice or a UBL invoice or credit note. Its
     * footer names Fakt-utils; the pages of the hybrid PDFs, which are sent to others, do not.
     */
    public byte[] visualizeXmlIntoPdf(byte[] xml) {
        return draw(xml, true);
    }

    private byte[] pagesForRecipient(byte[] xml) {
        return draw(xml, false);
    }

    private byte[] draw(byte[] xml, boolean namesProgram) {
        try {
            requireXmlWithinLimit(xml);
            Document document;
            try {
                document = XmlSupport.parse(xml);
            } catch (FacturxException e) {
                throw new FacturxException(FacturxException.Code.VISUALIZATION, "Could not visualize XML into PDF: " + e.getMessage(), e);
            }
            NationalFormat format = NationalFormat.of(document);
            byte[] pdf = format == null || format.vesId(document.getDocumentElement()).isEmpty()
                ? visualizationSupport().render(document, pageLanguage, namesProgram)
                : drawNationalFormat(format, document, namesProgram);
            if (pdf == null || pdf.length == 0) {
                throw new FacturxException(FacturxException.Code.NO_VISUALIZATION, "The visualizer did not produce a PDF.");
            }
            return pdf;
        } catch (Exception e) {
            if (e instanceof FacturxException facturxException) {
                throw facturxException;
            }
            throw new FacturxException(FacturxException.Code.VISUALIZATION, "Could not visualize XML into PDF: " + e.getMessage(), e);
        }
    }

    /**
     * An anonymized copy of a CII invoice or a UBL invoice or credit note, as UTF-8 XML: party
     * names, addresses, contacts, party and tax identifiers, bank accounts, document numbers,
     * references, notes and attachments are replaced; amounts, tax, currencies, countries, dates,
     * quantities, item names and the profile stay. The input is not changed.
     */
    public byte[] anonymizeXml(byte[] xml) {
        requireXmlWithinLimit(xml);
        return XmlAnonymizationSupport.anonymize(xml);
    }

    /**
     * An anonymized Factur-X PDF built from a CII invoice: the XML is anonymized as by
     * {@link #anonymizeXml(byte[])}, its pages are drawn from the anonymized XML by the visualizer,
     * and the anonymized XML is attached. Nothing of the original PDF is reused, so no name or
     * address can stay on a page or in the PDF metadata.
     */
    public byte[] anonymizeToFacturx(byte[] ciiXml) {
        return anonymizeToFacturx(ciiXml, null);
    }

    /**
     * As {@link #anonymizeToFacturx(byte[])}, but the one temporary file the build needs is created
     * in {@code stagingDirectory} (the worker's private job directory) instead of the system
     * temporary directory; {@code null} keeps the system default.
     */
    public byte[] anonymizeToFacturx(byte[] ciiXml, Path stagingDirectory) {
        requireXmlWithinLimit(ciiXml);
        byte[] anonymized = XmlAnonymizationSupport.anonymize(ciiXml);
        if (!isCiiSyntax(anonymized)) {
            throw new FacturxException(FacturxException.Code.ANONYMIZE_UBL, "A Factur-X PDF carries CII XML; save the anonymized copy of a UBL invoice as XML.");
        }
        byte[] pages = pagesForRecipient(anonymized);
        return FacturxPdfContainerSupport.createFacturxFromRenderedPdf(pages, anonymized, stagingDirectory);
    }

    /**
     * A test invoice with fictional companies, as a UBL invoice or credit note, or in its own format when that
     * is ebInterface, FatturaPA or KSeF FA(3). The other formats are made from the UBL: CII by {@link #convertUblToCiiContent(Path, byte[])}, a PDF by
     * {@link #convertToFacturx(byte[], Path)}.
     */
    public byte[] createTestInvoice(TestInvoice invoice) {
        return switch (invoice.format().container()) {
            case EBINTERFACE -> EbInterfaceWriter.write(invoice);
            case FATTURAPA -> FatturaPaWriter.write(invoice);
            case KSEF -> KsefWriter.write(invoice);
            case UBL, CII, PDF -> TestInvoiceWriter.write(invoice);
        };
    }

    /**
     * A Factur-X PDF built from a CII invoice or a UBL invoice or credit note. UBL is converted to CII first; the
     * pages are drawn from the CII by the visualizer, and the CII is attached. Its specification (BT-24) becomes
     * {@link #facturxSpecification(String)}; nothing else in the CII changes. The invoice is not validated. The one
     * temporary file the build needs is created in {@code stagingDirectory}; {@code null} uses the system temporary
     * directory.
     */
    public byte[] convertToFacturx(byte[] xml, Path stagingDirectory) {
        requireXmlWithinLimit(xml);
        byte[] cii = FacturxConversionSupport.ciiForFacturx(xml);
        return FacturxPdfContainerSupport.createFacturxFromRenderedPdf(pagesForRecipient(cii), cii, stagingDirectory);
    }

    /**
     * A ZUGFeRD PDF with the reference profile XRECHNUNG, the hybrid German public buyers take: built as
     * {@link #convertToFacturx(byte[], Path)}, but the CII names XRechnung 3.0 as its specification (BT-24, see
     * {@link #xrechnungSpecification(String)}) and is attached as {@code xrechnung.xml}. Nothing else in the CII
     * changes and nothing is made up: the CII must pass the XRechnung rules in force, otherwise the conversion is
     * refused with the rules it fails (a buyer reference, BT-10, or the seller contact, BG-6, for example).
     */
    public byte[] convertToZugferdXRechnung(byte[] xml, Path stagingDirectory) {
        requireXmlWithinLimit(xml);
        byte[] cii = FacturxConversionSupport.ciiForXRechnungPdf(xml);
        List<ValidationIssue> failures = validateXml(cii, "xrechnung.xml", ValidationProfile.DEFAULT).issues().stream()
            .filter(issue -> issue.fatal() || issue.error())
            .toList();
        if (!failures.isEmpty()) {
            throw new FacturxException(FacturxException.Code.XRECHNUNG_VALIDATION, FacturxConversionSupport.xrechnungRefusal(failures));
        }
        return FacturxPdfContainerSupport.createFacturxFromRenderedPdf(pagesForRecipient(cii), cii, stagingDirectory);
    }

    /**
     * The specification identifier (BT-24) that a ZUGFeRD XRECHNUNG PDF made from an invoice with
     * {@code specification} carries: XRechnung of any release, EN 16931 and its restrictions without extensions
     * become XRechnung 3.0.
     *
     * @throws FacturxException for an extension, MINIMUM, BASIC WL or anything outside EN 16931
     */
    public static String xrechnungSpecification(String specification) {
        return FacturxConversionSupport.xrechnungSpecification(specification);
    }

    /**
     * The specification identifier (BT-24) that a Factur-X PDF made from an invoice with {@code specification}
     * carries. Factur-X, ZUGFeRD, EN 16931 and XRechnung identifiers stay. Another restriction of EN 16931, such as
     * Peppol BIS Billing, becomes EN 16931 and another extension becomes Factur-X EXTENDED.
     *
     * @throws FacturxException when the invoice does not follow EN 16931, so no Factur-X profile is known to fit
     */
    public static String facturxSpecification(String specification) {
        return FacturxConversionSupport.facturxSpecification(specification);
    }

    public boolean isCiiSyntax(byte[] xml) {
        return FacturxXmlSupport.isCiiSyntax(xml);
    }

    public boolean isUblSyntax(byte[] xml) {
        return FacturxXmlSupport.isUblSyntax(xml);
    }

    public boolean isCdarSyntax(byte[] xml) {
        return FacturxXmlSupport.isCdarSyntax(xml);
    }

    /**
     * What a conversion from UBL to CII or from CII to UBL left out, as "parent/element: value" lines; empty when
     * every value of {@code source} is in {@code converted}. The converters themselves do not report it.
     */
    public List<String> contentLostByConversion(byte[] source, byte[] converted) {
        requireXmlWithinLimit(source);
        requireXmlWithinLimit(converted);
        return ConversionLoss.find(source, converted);
    }

    public Path convertUblToCii(Path sourceInvoice, byte[] ublXml) {
        return FacturxConversionSupport.convertUblToCii(sourceInvoice, ublXml);
    }

    public UblToCiiResult convertUblToCiiContent(Path sourceInvoice, byte[] ublXml) {
        return FacturxConversionSupport.convertUblToCiiContent(sourceInvoice, ublXml);
    }

    public Path convertCiiToUbl(Path sourceInvoice, byte[] ciiXml) {
        return FacturxConversionSupport.convertCiiToUbl(sourceInvoice, ciiXml);
    }

    public CiiToUblResult convertCiiToUblContent(Path sourceInvoice, byte[] ciiXml) {
        return FacturxConversionSupport.convertCiiToUblContent(sourceInvoice, ciiXml);
    }

    private XmlVisualizationSupport visualizationSupport() {
        XmlVisualizationSupport current = visualizationSupport;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (visualizationSupport == null) {
                // The visualizer keeps its loaded theme in this instance.
                visualizationSupport = new XmlVisualizationSupport();
            }
            return visualizationSupport;
        }
    }

    static DocumentDetails determineDocumentDetails(Document document) {
        return FacturxDocumentIdentitySupport.determineDocumentDetails(document);
    }

    static String latestFranceCtcVesId(String artifactId) {
        return FacturxValidationRegistrySupport.latestFranceCtcVesId(artifactId);
    }

    static void replaceFile(Path temp, Path target) throws Exception {
        AtomicFileSupport.replace(temp, target);
    }

    /**
     * Moves an already validated staged file onto {@code target} with the same
     * backup-and-restore guarantee as the strict saves: if the replacement fails,
     * the previous contents of {@code target} are put back.
     */
    public void publishStagedFile(Path staged, Path target) {
        if (staged == null || target == null) {
            throw new FacturxException(FacturxException.Code.SAVE_TARGET, "A staged file and a target are required.");
        }
        try {
            AtomicFileSupport.replace(staged, target);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.REPLACE_FILE, "Could not replace " + target.toAbsolutePath() + ": " + e.getMessage(), e);
        }
    }

    static record DocumentIdentity(
        String syntaxId,
        String profileName,
        String vesId
    ) {
    }

    static record FacturxVesid(String vesId, String profileName) {
    }

    static record FranceFluxVesid(String syntaxId, String profileName, String vesId) {
    }

    enum PdfHybridStandard {
        NONE,
        FACTUR_X,
        ZUGFERD,
        XRECHNUNG
    }

    static record PdfHybridIdentity(
        PdfHybridStandard standard,
        String profile) {

        static final PdfHybridIdentity NONE =
            new PdfHybridIdentity(PdfHybridStandard.NONE, "");
    }

    static record PdfInspection(int pageCount, PdfHybridIdentity hybridIdentity) {
    }
}

package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import com.helger.ddd.DocumentDetails;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

final class FacturxXmlSupport {

    static FacturxDocument open(FacturxService service, Path invoice, boolean validate) {
        try {
            Path source = invoice.toAbsolutePath();
            FacturxService.requireSourceFileWithinLimit(source);
            if (isPdf(source)) {
                FacturxService.PdfInspection inspection = FacturxPdfInspectionSupport.inspectPdf(source);
                byte[] xml = FacturxPdfInspectionSupport.extractPrimaryXml(source);
                InvoiceSummary summary = summarize(xml, inspection.hybridIdentity());
                ValidationReport report = validate
                    ? service.validatePdf(source, inspection, xml)
                    : new ValidationReport();
                return new FacturxDocument(
                    source,
                    InvoiceSourceType.PDF,
                    inspection.pageCount(),
                    xml,
                    XmlSupport.decode(xml),
                    summary,
                    report,
                    summary.vesId()
                );
            }

            if (isXml(source)) {
                byte[] xml = readXmlFile(source);
                InvoiceSummary summary = summarize(xml);
                ValidationReport report = validate
                    ? service.validateXml(xml, source.getFileName().toString())
                    : new ValidationReport();
                return new FacturxDocument(
                    source,
                    InvoiceSourceType.XML,
                    0,
                    xml,
                    XmlSupport.decode(xml),
                    summary,
                    report,
                    summary.vesId()
                );
            }

            throw new FacturxException(FacturxException.Code.INPUT_FORMAT, "Open a Factur-X .pdf file or a standalone .xml invoice using CII, UBL, ebInterface, FatturaPA or KSeF syntax.");
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.OPEN_INVOICE, "Could not open invoice: " + e.getMessage(), e);
        }
    }

    static OpenedXmlInvoice openXmlWithAnalysis(Path invoice) {
        try {
            Path source = invoice.toAbsolutePath();
            FacturxService.requireSourceFileWithinLimit(source);
            if (!isXml(source)) {
                throw new FacturxException(FacturxException.Code.INPUT_FORMAT, "Open a Factur-X .pdf file or a standalone .xml invoice using CII, UBL, ebInterface, FatturaPA or KSeF syntax.");
            }
            byte[] xml = readXmlFile(source);
            XmlInvoiceAnalysis analysis = analyzeXml(xml);
            InvoiceSummary summary = analysis.summary();
            FacturxDocument document = new FacturxDocument(
                source,
                InvoiceSourceType.XML,
                0,
                xml,
                XmlSupport.decode(xml),
                summary,
                new ValidationReport(),
                summary.vesId()
            );
            return new OpenedXmlInvoice(document, analysis);
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.OPEN_INVOICE, "Could not open invoice: " + e.getMessage(), e);
        }
    }

    static SaveResult overwriteXml(FacturxService service, Path sourceXml, byte[] editedXml) {
        return overwriteXml(service, sourceXml, editedXml, SaveOptions.STRICT);
    }

    static SaveResult overwriteXml(FacturxService service, Path sourceXml, byte[] editedXml, SaveOptions options) {
        return overwriteXml(sourceXml, editedXml, options, service::validateXml);
    }

    static SaveResult overwriteXml(Path targetXml, byte[] editedXml, SaveOptions options, XmlSaveValidator validator) {
        if (validator == null) {
            throw new FacturxException(FacturxException.Code.VALIDATOR_REQUIRED, "An XML save validator is required.");
        }
        SaveOptions saveOptions = saveOptions(options);
        FacturxService.requireXmlWithinLimit(editedXml);
        // The validator and the write see the same content: a caller that changes
        // its array afterwards, or a validator that changes its copy, cannot
        // separate the bytes that were validated from the bytes that are saved.
        byte[] xml = editedXml.clone();
        ValidationReport report = validator.validate(xml.clone(), targetXml.getFileName().toString());
        if (report == null) {
            throw new FacturxException(FacturxException.Code.NO_REPORT, "Cannot save: XML validation produced no report.");
        }
        if (!FacturxService.canProceedWithXmlReport(report, saveOptions)) {
            throw new FacturxException(FacturxException.Code.XML_VALIDATION, "Cannot save: XML validation failed. " + report.summary());
        }
        try {
            Path target = targetXml.toAbsolutePath();
            writeXmlAtomically(target, xml);
            return new SaveResult(target, report);
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.OVERWRITE_XML, "Could not overwrite XML file: " + e.getMessage(), e);
        }
    }

    static SaveResult saveXml(FacturxService service, Path outputXml, byte[] editedXml, SaveOptions options, ValidationProfile profile) {
        SaveOptions saveOptions = saveOptions(options);
        FacturxService.requireXmlWithinLimit(editedXml);
        // Validate and write one private copy, as overwriteXml does.
        byte[] xml = editedXml.clone();
        ValidationProfile validationProfile = profile == null ? ValidationProfile.DEFAULT : profile;
        ValidationReport report = service.validateXml(xml, outputXml.getFileName().toString(), validationProfile);
        if (!FacturxService.canProceedWithXmlReport(report, saveOptions)) {
            throw new FacturxException(FacturxException.Code.XML_VALIDATION, "Cannot save: XML validation failed. " + report.summary());
        }
        try {
            Path target = outputXml.toAbsolutePath();
            writeXmlAtomically(target, xml);
            return new SaveResult(target, report);
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.SAVE_XML, "Could not save XML file: " + e.getMessage(), e);
        }
    }

    static SaveResult saveXmlWithoutValidation(Path outputXml, byte[] xml) {
        try {
            Path target = outputXml.toAbsolutePath();
            writeXmlAtomically(target, xml);
            return new SaveResult(target, new ValidationReport());
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.SAVE_XML, "Could not save XML file: " + e.getMessage(), e);
        }
    }

    private static SaveOptions saveOptions(SaveOptions options) {
        return options == null ? SaveOptions.STRICT : options;
    }

    static byte[] readXmlFile(Path sourceXml) {
        try {
            Path source = sourceXml.toAbsolutePath();
            FacturxService.requireSourceFileWithinLimit(source);
            if (Files.size(source) > FacturxService.MAX_XML_BYTES) {
                throw new FacturxException(FacturxException.Code.XML_LIMIT, "XML file exceeds the " + FacturxService.MAX_XML_BYTES / (1024 * 1024) + " MiB limit.");
            }
            // The size check above is only an early exit; bound the read itself so a
            // file that grows in between cannot exceed the limit.
            try (var input = Files.newInputStream(source)) {
                byte[] bytes = input.readNBytes((int) FacturxService.MAX_XML_BYTES + 1);
                if (bytes.length > FacturxService.MAX_XML_BYTES) {
                    throw new FacturxException(FacturxException.Code.XML_LIMIT, "XML file exceeds the " + FacturxService.MAX_XML_BYTES / (1024 * 1024) + " MiB limit.");
                }
                return bytes;
            }
        } catch (FacturxException e) {
            throw e;
        } catch (Exception e) {
            throw new FacturxException(FacturxException.Code.READ_XML, "Could not read XML file: " + e.getMessage(), e);
        }
    }

    private static void writeXmlAtomically(Path target, byte[] xml) throws Exception {
        FacturxService.requireXmlWithinLimit(xml);
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Path temp = createSiblingTempFile(parent, ".facturx-save-", ".xml");
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(xml);
            FacturxService.writeFully(channel, buffer);
            channel.force(true);
            if (channel.size() != xml.length) {
                throw new IOException("Staged XML file size does not match the input.");
            }
        } catch (Exception e) {
            deleteQuietly(temp);
            throw e;
        }

        try {
            FacturxService.replaceFile(temp, target);
        } catch (Exception e) {
            deleteQuietly(temp);
            throw e;
        }
    }

    static InvoiceSummary summarize(byte[] xml) {
        return summarize(xml, FacturxService.PdfHybridIdentity.NONE);
    }

    static InvoiceSummary summarize(byte[] xml, Path source) {
        requireXmlWithinLimit(xml);
        FacturxService.PdfHybridIdentity hybridIdentity = source != null && isPdf(source)
            ? FacturxPdfInspectionSupport.detectPdfHybridIdentity(source)
            : FacturxService.PdfHybridIdentity.NONE;
        return summarize(xml, hybridIdentity);
    }

    static InvoiceSummary summarize(byte[] xml, FacturxService.PdfHybridIdentity hybridIdentity) {
        requireXmlWithinLimit(xml);
        Document doc = XmlSupport.parse(xml);
        return summarize(doc, FacturxDocumentIdentitySupport.documentIdentity(doc, hybridIdentity));
    }

    static XmlInvoiceAnalysis analyzeXml(byte[] xml) {
        requireXmlWithinLimit(xml);
        Document document = XmlSupport.parse(xml);
        DocumentDetails details = FacturxDocumentIdentitySupport.determineDocumentDetails(document);
        FacturxService.DocumentIdentity identity = FacturxDocumentIdentitySupport.documentIdentity(document, FacturxService.PdfHybridIdentity.NONE, details);
        String syntaxId = details == null ? "" : safe(details.getSyntaxID());
        boolean cdar = FacturxDocumentIdentitySupport.isCdar(document, syntaxId);
        return new XmlInvoiceAnalysis(
            summarize(document, identity),
            PeppolService.findEndpoints(document),
            PeppolService.determineDocumentTypeIdentifier(details),
            cdar,
            !cdar && FacturxDocumentIdentitySupport.isCii(document, syntaxId),
            !cdar && isUbl(document),
            PeppolService.determineProcessIdentifier(details),
            List.of(partyDetails(document, PeppolParty.SELLER), partyDetails(document, PeppolParty.BUYER)));
    }

    /**
     * The VAT identifier (schemeID VA in CII, the VAT tax scheme in UBL), another tax registration (CII FC,
     * any other UBL tax scheme) and the address's country code of one party.
     */
    static InvoicePartyDetails partyDetails(Document doc, PeppolParty party) {
        NationalFormat format = NationalFormat.of(doc);
        if (format != null) {
            return format.partyDetails(doc.getDocumentElement(), party);
        }
        String cii = "//*[local-name()='" + (party == PeppolParty.SELLER ? "SellerTradeParty" : "BuyerTradeParty") + "']";
        String ubl = "/*[local-name()='Invoice' or local-name()='CreditNote']/*[local-name()='"
            + (party == PeppolParty.SELLER ? "AccountingSupplierParty" : "AccountingCustomerParty")
            + "']/*[local-name()='Party']";
        String ciiTax = cii + "/*[local-name()='SpecifiedTaxRegistration']/*[local-name()='ID']";
        String ublVatScheme = "*[local-name()='TaxScheme']/*[local-name()='ID']='VAT'";
        String ublTax = ubl + "/*[local-name()='PartyTaxScheme']";
        return new InvoicePartyDetails(
            party,
            firstText(doc,
                "string((" + ciiTax + "[@schemeID='VA'])[1])",
                "string((" + ublTax + "[" + ublVatScheme + "]/*[local-name()='CompanyID'])[1])"),
            firstText(doc,
                "string((" + ciiTax + "[@schemeID='FC'])[1])",
                "string((" + ublTax + "[not(" + ublVatScheme + ")]/*[local-name()='CompanyID'])[1])"),
            firstText(doc,
                "string((" + cii + "/*[local-name()='PostalTradeAddress']/*[local-name()='CountryID'])[1])",
                "string((" + ubl + "/*[local-name()='PostalAddress']/*[local-name()='Country']"
                    + "/*[local-name()='IdentificationCode'])[1])"));
    }

    private static InvoiceSummary summarize(Document doc, FacturxService.DocumentIdentity identity) {
        NationalFormat format = NationalFormat.of(doc);
        if (format != null) {
            return format.summarize(doc.getDocumentElement(), identity);
        }
        return new InvoiceSummary(
            firstText(doc,
                "string(//*[local-name()='ExchangedDocument']/*[local-name()='ID'])",
                "string(/*[local-name()='Invoice']/*[local-name()='ID'])",
                "string(/*[local-name()='CreditNote']/*[local-name()='ID'])"),
            firstText(doc,
                "string(//*[local-name()='ExchangedDocument']/*[local-name()='TypeCode'])",
                "string(/*[local-name()='Invoice']/*[local-name()='InvoiceTypeCode'])",
                "string(/*[local-name()='CreditNote']/*[local-name()='CreditNoteTypeCode'])"),
            firstText(doc,
                "string(//*[local-name()='IssueDateTime']//*[local-name()='DateTimeString'])",
                "string(/*[local-name()='Invoice']/*[local-name()='IssueDate'])",
                "string(/*[local-name()='CreditNote']/*[local-name()='IssueDate'])"),
            firstText(doc,
                "string(//*[local-name()='SellerTradeParty']/*[local-name()='Name'])",
                "string(//*[local-name()='AccountingSupplierParty']//*[local-name()='PartyName']/*[local-name()='Name'])",
                "string(//*[local-name()='AccountingSupplierParty']//*[local-name()='PartyLegalEntity']/*[local-name()='RegistrationName'])"),
            firstText(doc,
                "string(//*[local-name()='BuyerTradeParty']/*[local-name()='Name'])",
                "string(//*[local-name()='AccountingCustomerParty']//*[local-name()='PartyName']/*[local-name()='Name'])",
                "string(//*[local-name()='AccountingCustomerParty']//*[local-name()='PartyLegalEntity']/*[local-name()='RegistrationName'])"),
            firstText(doc,
                "string(//*[local-name()='InvoiceCurrencyCode'])",
                "string(//*[local-name()='DocumentCurrencyCode'])"),
            Math.max(
                XmlSupport.count(doc, "count(//*[local-name()='IncludedSupplyChainTradeLineItem'])"),
                XmlSupport.count(doc, "count(//*[local-name()='InvoiceLine' or local-name()='CreditNoteLine'])")),
            firstText(doc,
                "string(//*[local-name()='TaxTotalAmount'])",
                "string(//*[local-name()='TaxTotal']/*[local-name()='TaxAmount'])"),
            // UBL BT-112 is the tax-inclusive total; PayableAmount (BT-115) already
            // has prepayments and rounding applied and belongs to the due amount below.
            firstText(doc,
                "string(//*[local-name()='GrandTotalAmount'])",
                "string(//*[local-name()='LegalMonetaryTotal']/*[local-name()='TaxInclusiveAmount'])"),
            firstText(doc,
                "string(//*[local-name()='DuePayableAmount'])",
                "string(//*[local-name()='LegalMonetaryTotal']/*[local-name()='PayableAmount'])"),
            firstText(doc,
                "string(//*[local-name()='GuidelineSpecifiedDocumentContextParameter']/*[local-name()='ID'])",
                "string(/*[local-name()='Invoice']/*[local-name()='CustomizationID'])",
                "string(/*[local-name()='CreditNote']/*[local-name()='CustomizationID'])"),
            identity.syntaxId(),
            identity.profileName(),
            identity.vesId()
        );
    }

    private static String firstText(Document document, String... expressions) {
        for (String expression : expressions) {
            String value = XmlSupport.text(document, expression);
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    static String prettyPrintXml(byte[] xml) {
        requireXmlWithinLimit(xml);
        return XmlSupport.prettyPrint(xml);
    }

    static boolean isCiiSyntax(byte[] xml) {
        try {
            requireXmlWithinLimit(xml);
            return isCiiSyntaxDocument(xml);
        } catch (FacturxException e) {
            return false;
        }
    }

    static boolean isUblSyntax(byte[] xml) {
        try {
            requireXmlWithinLimit(xml);
            return isUblSyntaxDocument(xml);
        } catch (FacturxException e) {
            return false;
        }
    }

    static boolean isCdarSyntax(byte[] xml) {
        try {
            requireXmlWithinLimit(xml);
            return isCdarSyntaxDocument(xml);
        } catch (FacturxException e) {
            return false;
        }
    }

    static boolean isCiiSyntaxDocument(byte[] xml) {
        Document document = XmlSupport.parse(xml);
        DocumentDetails details = FacturxDocumentIdentitySupport.determineDocumentDetails(document);
        String syntaxId = details == null ? "" : safe(details.getSyntaxID());
        return FacturxDocumentIdentitySupport.isCii(document, syntaxId);
    }

    static boolean isUblSyntaxDocument(byte[] xml) {
        return isUbl(XmlSupport.parse(xml));
    }

    private static boolean isUbl(Document document) {
        Element root = document.getDocumentElement();
        String rootName = root.getLocalName();
        String namespace = safe(root.getNamespaceURI());
        return ("Invoice".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2".equals(namespace))
            || ("CreditNote".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2".equals(namespace));
    }

    static boolean isCdarSyntaxDocument(byte[] xml) {
        Document document = XmlSupport.parse(xml);
        DocumentDetails details = FacturxDocumentIdentitySupport.determineDocumentDetails(document);
        String syntaxId = details == null ? "" : safe(details.getSyntaxID());
        return FacturxDocumentIdentitySupport.isCdar(document, syntaxId);
    }

    private static Path createSiblingTempFile(Path parent, String prefix, String suffix) throws IOException {
        return parent == null
            ? Files.createTempFile(prefix, suffix)
            : Files.createTempFile(parent, prefix, suffix);
    }


    private static void requireXmlWithinLimit(byte[] xml) {
        FacturxService.requireXmlWithinLimit(xml);
    }

    private static boolean isPdf(Path path) {
        return extension(path).equals("pdf");
    }

    private static boolean isXml(Path path) {
        return extension(path).equals("xml");
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static void deleteQuietly(Path path) {
        AtomicFileSupport.deleteQuietly(path);
    }

}

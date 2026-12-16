package com.facturxutils.desktop;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.GregorianCalendar;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;

/**
 * Creates the small, synthetic inputs used by the Windows performance harness.
 *
 * <p>The factory is test-scoped on purpose. It must never become a production
 * fixture path or add invoice samples to the repository.</p>
 */
final class PerformanceFixtureFactory {
    static final String TOKEN = "synthetic-peppol-utils-performance-v1";
    static final String CII_NAME = "fixture-cii.xml";
    static final String UBL_NAME = "fixture-ubl.xml";
    static final String PDF_NAME = "fixture-hybrid.pdf";
    static final String MANIFEST_NAME = ".performance-fixture.json";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Instant FIXED_INSTANT = Instant.parse("2026-01-01T00:00:00Z");
    private static final GregorianCalendar FIXED_DATE = GregorianCalendar.from(
        FIXED_INSTANT.atZone(java.time.ZoneOffset.UTC));

    private PerformanceFixtureFactory() {
    }

    static FixtureSet create(Path root) throws IOException {
        Files.createDirectories(root);
        Path cii = root.resolve(CII_NAME);
        Path ubl = root.resolve(UBL_NAME);
        Path pdf = root.resolve(PDF_NAME);

        Files.writeString(cii, ciiXml(), StandardCharsets.UTF_8);
        Files.writeString(ubl, ublXml(), StandardCharsets.UTF_8);
        writeHybridPdf(pdf, Files.readAllBytes(cii));

        Map<String, String> digests = Map.of(
            CII_NAME, sha256(cii),
            UBL_NAME, sha256(ubl),
            PDF_NAME, sha256(pdf));
        ObjectNode manifest = MAPPER.createObjectNode();
        manifest.put("schemaVersion", 1);
        manifest.put("token", TOKEN);
        ObjectNode files = manifest.putObject("files");
        digests.forEach(files::put);
        MAPPER.writeValue(root.resolve(MANIFEST_NAME).toFile(), manifest);
        return new FixtureSet(root, cii, ubl, pdf, TOKEN, fixtureDigest(root));
    }

    static FixtureSet load(Path root) throws IOException {
        Path manifestPath = root.resolve(MANIFEST_NAME);
        if (!Files.isRegularFile(manifestPath)) {
            throw new IOException("Performance fixture manifest is missing.");
        }
        var manifest = MAPPER.readTree(Files.readAllBytes(manifestPath));
        if (manifest.path("schemaVersion").asInt(-1) != 1
            || !TOKEN.equals(manifest.path("token").asText(""))) {
            throw new IOException("Performance fixture manifest is incompatible.");
        }
        for (String name : List.of(CII_NAME, UBL_NAME, PDF_NAME)) {
            Path file = root.resolve(name);
            if (!Files.exists(file) || !manifest.path("files").path(name).asText().equals(sha256(file))) {
                throw new IOException("Performance fixture digest mismatch.");
            }
        }
        return new FixtureSet(root, root.resolve(CII_NAME), root.resolve(UBL_NAME),
            root.resolve(PDF_NAME), TOKEN, fixtureDigest(root));
    }

    static void writeHybridPdf(Path output, byte[] xml) throws IOException {
        try (PDDocument document = new PDDocument()) {
            // PDFBox otherwise seeds the trailer ID from the current clock, which
            // would make this runtime-generated fixture needlessly non-reproducible.
            COSArray documentId = new COSArray();
            documentId.add(new COSString("synthetic-peppol-utils-performance-id"));
            documentId.add(new COSString("synthetic-peppol-utils-performance-id"));
            document.getDocument().setDocumentID(documentId);
            PDDocumentInformation information = document.getDocumentInformation();
            information.setTitle("Synthetic Fakt-utils performance fixture");
            information.setProducer("Fakt-utils performance harness");
            information.setCreationDate(FIXED_DATE);
            information.setModificationDate(FIXED_DATE);
            PDPage page = new PDPage();
            document.addPage(page);
            PDComplexFileSpecification specification = new PDComplexFileSpecification();
            specification.setFile("factur-x.xml");
            specification.setFileUnicode("factur-x.xml");
            PDEmbeddedFile embedded = new PDEmbeddedFile(document, new ByteArrayInputStream(xml));
            embedded.setSubtype("text/xml");
            embedded.setSize(xml.length);
            embedded.setCreationDate(FIXED_DATE);
            embedded.setModDate(FIXED_DATE);
            specification.setEmbeddedFile(embedded);
            specification.setEmbeddedFileUnicode(embedded);

            PDEmbeddedFilesNameTreeNode embeddedFiles = new PDEmbeddedFilesNameTreeNode();
            embeddedFiles.setNames(Map.of("factur-x.xml", specification));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(embeddedFiles);
            document.getDocumentCatalog().setNames(names);
            document.save(output.toFile());
        }
    }

    private static String ciiXml() {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:factur-x.eu:1p0:en16931</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>SYNTHETIC-PERFORMANCE-001</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime><udt:DateTimeString format="102">20260101</udt:DateTimeString></ram:IssueDateTime>
              </rsm:ExchangedDocument>
              <rsm:SupplyChainTradeTransaction>
                <ram:IncludedSupplyChainTradeLineItem>
                  <ram:AssociatedDocumentLineDocument><ram:LineID>1</ram:LineID></ram:AssociatedDocumentLineDocument>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty><ram:Name>Synthetic seller</ram:Name></ram:SellerTradeParty>
                  <ram:BuyerTradeParty><ram:Name>Synthetic buyer</ram:Name></ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                    <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
                    <ram:GrandTotalAmount currencyID="EUR">120.00</ram:GrandTotalAmount>
                    <ram:DuePayableAmount currencyID="EUR">120.00</ram:DuePayableAmount>
                  </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                </ram:ApplicableHeaderTradeSettlement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """;
    }

    private static String ublXml() {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017</cbc:CustomizationID>
              <cbc:ProfileID>FR1</cbc:ProfileID>
              <cbc:ID>SYNTHETIC-PERFORMANCE-002</cbc:ID>
              <cbc:IssueDate>2026-01-01</cbc:IssueDate>
              <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cac:AccountingSupplierParty><cac:Party><cac:PartyName><cbc:Name>Synthetic seller</cbc:Name></cac:PartyName></cac:Party></cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty><cac:Party><cac:PartyName><cbc:Name>Synthetic buyer</cbc:Name></cac:PartyName></cac:Party></cac:AccountingCustomerParty>
              <cac:LegalMonetaryTotal><cbc:TaxExclusiveAmount>100.00</cbc:TaxExclusiveAmount></cac:LegalMonetaryTotal>
              <cac:InvoiceLine><cbc:ID>1</cbc:ID><cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
                <cac:Item><cbc:Name>Synthetic service</cbc:Name></cac:Item>
                <cac:Price><cbc:PriceAmount>100.00</cbc:PriceAmount></cac:Price>
              </cac:InvoiceLine>
            </Invoice>
            """;
    }

    static String sha256(Path path) throws IOException {
        return sha256(Files.readAllBytes(path));
    }

    static String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(digest(bytes));
    }

    static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is required by the performance fixture.", exception);
        }
    }

    private static String fixtureDigest(Path root) throws IOException {
        StringBuilder combined = new StringBuilder();
        combined.append(CII_NAME).append(':').append(sha256(root.resolve(CII_NAME))).append('\n');
        combined.append(UBL_NAME).append(':').append(sha256(root.resolve(UBL_NAME))).append('\n');
        combined.append(PDF_NAME).append(':').append(sha256(root.resolve(PDF_NAME))).append('\n');
        return sha256(combined.toString());
    }

    record FixtureSet(
        Path root,
        Path cii,
        Path ubl,
        Path pdf,
        String correctnessToken,
        String fixtureDigest
    ) {
    }
}

package com.facturxutils.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.CommandLinePaths;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FacturxCliTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path temporaryDirectory;

    @Test
    void unknownCommandReturnsJsonErrorAndNonzeroExitCode() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"unknown"},
            new PrintStream(output), new PrintStream(error));

        assertEquals(2, exitCode);
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertTrue(error.toString(StandardCharsets.UTF_8).startsWith("{\"error\":\"Unknown command:"));
    }

    @Test
    void missingArgumentReturnsJsonErrorWithoutUsageText() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"inspect"},
            new PrintStream(output), new PrintStream(error));

        assertEquals(2, exitCode);
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertEquals("{\"error\":\"Missing required argument.\"}" + System.lineSeparator(),
            error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void successfulCommandWritesOnlyToTheSuppliedOutputStream() throws Exception {
        Path xml = temporaryDirectory.resolve("invoice.xml");
        Files.writeString(xml, "<broken>", StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"validate", xml.toString()},
            new PrintStream(output), new PrintStream(error));

        assertEquals(0, exitCode);
        JsonNode json = parseJson(output);
        assertTrue(json.has("fatalCount"));
        assertTrue(json.has("errorCount"));
        assertTrue(json.has("blockingCount"));
        assertTrue(json.has("warningCount"));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void anArgumentTooManyIsRefusedBeforeAnyFileIsWritten() throws Exception {
        Path xml = temporaryDirectory.resolve("surplus.xml");
        Files.writeString(xml, invoiceXml("CLI-SURPLUS"), StandardCharsets.UTF_8);
        Path out = temporaryDirectory.resolve("surplus-out.xml");
        for (String[] args : List.of(
            new String[] {"inspect", xml.toString(), "--json"},
            new String[] {"extract", xml.toString(), out.toString(), "--force"},
            new String[] {"save", xml.toString(), xml.toString(), out.toString()})) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ByteArrayOutputStream error = new ByteArrayOutputStream();

            int exitCode = FacturxCli.run(args, new PrintStream(output), new PrintStream(error));

            assertEquals(2, exitCode, args[0]);
            assertEquals("", output.toString(StandardCharsets.UTF_8), args[0]);
            assertTrue(parseJson(error).path("error").asText().startsWith("Unexpected argument: "), args[0]);
            assertFalse(Files.exists(out), args[0]);
        }
    }

    @Test
    void aResultThatCannotBeWrittenIsNotASuccess() throws Exception {
        Path xml = temporaryDirectory.resolve("closed-pipe.xml");
        Files.writeString(xml, invoiceXml("CLI-PIPE"), StandardCharsets.UTF_8);
        OutputStream closedPipe = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("The pipe is being closed.");
            }
        };
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"validate", xml.toString()}, new PrintStream(closedPipe),
            new PrintStream(error));

        assertEquals(2, exitCode);
        assertEquals("Could not write the result to standard output.", parseJson(error).path("error").asText());
    }

    @Test
    void anUnregisteredRuleSetVersionIsAUsageErrorThatListsTheRegisteredOnes() throws Exception {
        Path xml = temporaryDirectory.resolve("unregistered.xml");
        Files.writeString(xml, invoiceXml("CLI-UNREGISTERED"), StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"validate", xml.toString(), "--rule-set-version", "1999.1"},
            new PrintStream(output), new PrintStream(error));

        assertEquals(2, exitCode);
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        String message = parseJson(error).path("error").asText();
        assertTrue(message.contains("1999.1") && message.contains("Registered versions, newest first:"), message);
    }

    @Test
    void validateRefusesAFileThatIsNeitherPdfNorXml() throws Exception {
        Path text = temporaryDirectory.resolve("invoice.txt");
        Files.writeString(text, invoiceXml("CLI-TXT"), StandardCharsets.UTF_8);
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"validate", text.toString()},
            new PrintStream(new ByteArrayOutputStream()), new PrintStream(error));

        assertEquals(2, exitCode);
        assertTrue(parseJson(error).path("error").asText().contains(".pdf"), error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void extractNeverWritesOverItsInputPdf() throws Exception {
        Path pdf = temporaryDirectory.resolve("same.pdf");
        Files.writeString(pdf, "%PDF-1.7 not really", StandardCharsets.ISO_8859_1);
        byte[] before = Files.readAllBytes(pdf);
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"extract", pdf.toString(), pdf.toString()},
            new PrintStream(new ByteArrayOutputStream()), new PrintStream(error));

        assertEquals(2, exitCode);
        assertTrue(parseJson(error).path("error").asText().contains("input PDF"), error.toString(StandardCharsets.UTF_8));
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(pdf)));
    }

    @Test
    void validateNamesTheRuleSetVersionAndAcceptsAnOlderOne() throws Exception {
        Path xml = temporaryDirectory.resolve("versions.xml");
        Files.writeString(xml, invoiceXml("CLI-VERSIONS"), StandardCharsets.UTF_8);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        assertEquals(0, FacturxCli.run(new String[] {"validate", xml.toString()},
            new PrintStream(output), new PrintStream(error)), error.toString(StandardCharsets.UTF_8));
        JsonNode ruleSet = parseJson(output).path("ruleSet");
        assertTrue(ruleSet.path("versions").size() > 1, ruleSet.toString());
        assertEquals(ruleSet.path("latestVersion").asText(), ruleSet.path("version").asText());
        assertTrue(ruleSet.path("name").asText().contains(ruleSet.path("version").asText()), ruleSet.toString());
        assertEquals(ruleSet.path("versions").size(), ruleSet.path("names").size());
        String older = ruleSet.path("versions").get(1).asText();

        ByteArrayOutputStream olderOutput = new ByteArrayOutputStream();
        assertEquals(0, FacturxCli.run(new String[] {"validate", xml.toString(), "--rule-set-version", older},
            new PrintStream(olderOutput), new PrintStream(error)), error.toString(StandardCharsets.UTF_8));
        assertEquals(older, parseJson(olderOutput).path("ruleSet").path("version").asText());

        ByteArrayOutputStream badError = new ByteArrayOutputStream();
        assertEquals(2, FacturxCli.run(new String[] {"validate", xml.toString(), "--version"},
            new PrintStream(new ByteArrayOutputStream()), new PrintStream(badError)));
        assertTrue(badError.toString(StandardCharsets.UTF_8).contains("Unknown validate option"));
    }

    @Test
    void inspectWritesSuccessfulMachineReadableJson() throws Exception {
        Path xml = temporaryDirectory.resolve("inspect.xml");
        Files.writeString(xml, invoiceXml("CLI-INSPECT"), StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"inspect", xml.toString()},
            new PrintStream(output), new PrintStream(error));

        JsonNode json = parseJson(output);
        assertEquals(0, exitCode);
        assertEquals("XML", json.path("type").asText());
        assertEquals("CLI-INSPECT", json.path("invoiceId").asText());
        assertTrue(json.has("fatalCount"));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void extractWritesSuccessfulMachineReadableJson() throws Exception {
        byte[] xml = invoiceXml("CLI-EXTRACT").getBytes(StandardCharsets.UTF_8);
        Path pdf = createPdfWithAttachment(xml);
        Path extracted = temporaryDirectory.resolve("extracted.xml");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"extract", pdf.toString(), extracted.toString()},
            new PrintStream(output), new PrintStream(error));

        JsonNode json = parseJson(output);
        assertEquals(0, exitCode);
        assertEquals(extracted.toAbsolutePath().toString(), json.path("wrote").asText());
        assertEquals(xml.length, Files.size(extracted));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void saveWritesSuccessfulMachineReadableJson() throws Exception {
        Path invoice = temporaryDirectory.resolve("save.xml");
        Path edited = temporaryDirectory.resolve("edited.xml");
        String original = invoiceXml("CLI-SAVE");
        Files.writeString(invoice, original, StandardCharsets.UTF_8);
        Files.writeString(edited, original.replace("CLI-SAVE", "CLI-SAVED"), StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"save", invoice.toString(), edited.toString()},
            new PrintStream(output), new PrintStream(error));

        JsonNode json = parseJson(output);
        assertEquals(0, exitCode);
        assertEquals(invoice.toAbsolutePath().toString(), json.path("wrote").asText());
        assertTrue(json.has("fatalCount"));
        assertTrue(Files.readString(invoice, StandardCharsets.UTF_8).contains("CLI-SAVED"));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    @Test
    void jsonOutputIsAsciiSoAnyConsoleCodePageKeepsNonAsciiText() throws Exception {
        String name = new String(new int[] {0x141, 0xF3, 'd', 0x17A, ' ', 'S', 'o', 'c', 'i', 0xE9, 't', 0xE9}, 0, 12);
        Path folder = Files.createDirectories(temporaryDirectory.resolve(name));
        Path invoice = folder.resolve("save.xml");
        Path edited = folder.resolve("edited.xml");
        String original = invoiceXml("CLI-ASCII");
        Files.writeString(invoice, original, StandardCharsets.UTF_8);
        Files.writeString(edited, original.replace("CLI-ASCII", "CLI-ASCII-2"), StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"save", invoice.toString(), edited.toString()},
            new PrintStream(output), new PrintStream(error));

        assertEquals(0, exitCode, error.toString(StandardCharsets.UTF_8));
        for (byte b : output.toByteArray()) {
            assertTrue(b >= 0, "the JSON output must be pure ASCII");
        }
        assertEquals(invoice.toAbsolutePath().toString(), parseJson(output).path("wrote").asText());
    }

    @Test
    void findsPathArgumentsWhoseCharactersTheCodePageLost() throws Exception {
        Assumptions.assumeTrue(CommandLinePaths.argumentsMayLoseCharacters(), "arguments arrive exactly here");
        Path folder = Files.createDirectories(temporaryDirectory.resolve(
            codePoints('V', 'i', 0x1EC7, 't', '-', 0x141, 0xF3, 'd', 0x17A)));
        Path invoice = folder.resolve(codePoints('h', 0xF3, 'a', '-', 0x111, 0x1A1, 'n', '.', 'x', 'm', 'l'));
        Path edited = folder.resolve(codePoints('s', 0x1EED, 'a', '.', 'x', 'm', 'l'));
        String original = invoiceXml("CLI-LOSSY");
        Files.writeString(invoice, original, StandardCharsets.UTF_8);
        Files.writeString(edited, original.replace("CLI-LOSSY", "CLI-LOSSY-2"), StandardCharsets.UTF_8);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode = FacturxCli.run(new String[] {"inspect", lossy(invoice)},
            new PrintStream(output), new PrintStream(error));
        assertEquals(0, exitCode, error.toString(StandardCharsets.UTF_8));
        assertEquals(invoice.toAbsolutePath().toString(), parseJson(output).path("source").asText());

        output.reset();
        exitCode = FacturxCli.run(new String[] {"save", lossy(invoice), lossy(edited)},
            new PrintStream(output), new PrintStream(error));
        assertEquals(0, exitCode, error.toString(StandardCharsets.UTF_8));
        assertEquals(invoice.toAbsolutePath().toString(), parseJson(output).path("wrote").asText());
        assertTrue(Files.readString(invoice, StandardCharsets.UTF_8).contains("CLI-LOSSY-2"));

        output.reset();
        Path pdf = createPdfWithAttachment(original.getBytes(StandardCharsets.UTF_8));
        exitCode = FacturxCli.run(new String[] {"extract", pdf.toString(), lossy(folder) + File.separator + "out.xml"},
            new PrintStream(output), new PrintStream(error));
        assertEquals(0, exitCode, error.toString(StandardCharsets.UTF_8));
        assertEquals(folder.resolve("out.xml").toAbsolutePath().toString(), parseJson(output).path("wrote").asText());
        assertTrue(Files.isRegularFile(folder.resolve("out.xml")));
    }

    @Test
    void refusesAPathArgumentThatCanNameSeveralFilesAndWritesNothing() throws Exception {
        Assumptions.assumeTrue(CommandLinePaths.argumentsMayLoseCharacters(), "arguments arrive exactly here");
        Path plain = temporaryDirectory.resolve("don.xml");
        Path accented = temporaryDirectory.resolve(codePoints(0x111, 0x1A1, 'n', '.', 'x', 'm', 'l'));
        Path edited = temporaryDirectory.resolve("edited.xml");
        String original = invoiceXml("CLI-AMBIGUOUS");
        Files.writeString(plain, original, StandardCharsets.UTF_8);
        Files.writeString(accented, original, StandardCharsets.UTF_8);
        Files.writeString(edited, original.replace("CLI-AMBIGUOUS", "CLI-CHANGED"), StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"save", plain.toString(), edited.toString()},
            new PrintStream(output), new PrintStream(error));

        assertEquals(2, exitCode);
        assertEquals("", output.toString(StandardCharsets.UTF_8));
        assertTrue(parseJson(error.toString(StandardCharsets.UTF_8)).path("error").asText().startsWith("Ambiguous path"),
            error.toString(StandardCharsets.UTF_8));
        assertEquals(original, Files.readString(plain, StandardCharsets.UTF_8));
        assertEquals(original, Files.readString(accented, StandardCharsets.UTF_8));
    }

    @Test
    void versionPrintsAPlainLine() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"--version"}, new PrintStream(output), new PrintStream(error));

        assertEquals(0, exitCode);
        assertTrue(output.toString(StandardCharsets.UTF_8).startsWith("Fakt-utils CLI "));
        assertEquals("", error.toString(StandardCharsets.UTF_8));
    }

    private static String codePoints(int... codePoints) {
        return new String(codePoints, 0, codePoints.length);
    }

    /** What the Windows ANSI code page makes of a path when it lacks every non-ASCII character. */
    private static String lossy(Path path) {
        StringBuilder argument = new StringBuilder();
        path.toAbsolutePath().toString().codePoints().forEach(c -> argument.append(c < 0x80 ? (char) c : '?'));
        return argument.toString();
    }

    @Test
    void validatesFlux10ThroughTheOrdinaryValidateCommand() throws Exception {
        Path xml = temporaryDirectory.resolve("flux10.xml");
        Files.writeString(xml,
            "<Report><ReportDocument><Id>TX-1</Id></ReportDocument></Report>",
            StandardCharsets.UTF_8);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();

        int exitCode = FacturxCli.run(new String[] {"validate", xml.toString()},
            new PrintStream(output), new PrintStream(error));

        String json = output.toString(StandardCharsets.UTF_8);
        assertEquals(0, exitCode);
        assertEquals("", error.toString(StandardCharsets.UTF_8));
        JsonNode parsed = parseJson(output);
        assertTrue(json.contains("fr.ctc.flux10:report:1.2"), json);
        assertFalse(json.contains("VESID-NOT-REGISTERED"), json);
        assertTrue(parsed.has("fatalCount"));
        assertTrue(parsed.has("errorCount"));
    }

    @Test
    void mainProcessReturnsNonzeroWithJsonOnlyError() throws Exception {
        String classPath = System.getProperty(
            "surefire.test.class.path", System.getProperty("java.class.path"));
        Process process = new ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp",
            classPath,
            FacturxCli.class.getName(),
            "inspect")
            .start();

        ProcessResult result = finish(process);

        assertEquals(2, result.exitCode());
        assertEquals("", result.output());
        assertEquals("{\"error\":\"Missing required argument.\"}" + System.lineSeparator(), result.error());
    }

    private record ProcessResult(int exitCode, String output, String error) {
    }

    /**
     * Drains both streams while the process runs, so a full pipe cannot block it, and gives it two minutes:
     * a process that hangs is killed and fails the test instead of the whole build.
     */
    private static ProcessResult finish(Process process) throws Exception {
        process.getOutputStream().close();
        CompletableFuture<String> output = drain(process.getInputStream());
        CompletableFuture<String> error = drain(process.getErrorStream());
        if (!process.waitFor(2, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new AssertionError("The CLI process did not end within two minutes.");
        }
        return new ProcessResult(process.exitValue(), output.get(30, TimeUnit.SECONDS),
            error.get(30, TimeUnit.SECONDS));
    }

    private static CompletableFuture<String> drain(InputStream stream) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private JsonNode parseJson(ByteArrayOutputStream output) throws Exception {
        return JSON.readTree(output.toString(StandardCharsets.UTF_8));
    }

    private JsonNode parseJson(String output) throws Exception {
        return JSON.readTree(output);
    }

    private Path createPdfWithAttachment(byte[] xml) throws Exception {
        Path pdf = temporaryDirectory.resolve("with-attachment.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PDComplexFileSpecification specification = new PDComplexFileSpecification();
            specification.setFile("factur-x.xml");
            specification.setFileUnicode("factur-x.xml");
            try (ByteArrayInputStream input = new ByteArrayInputStream(xml)) {
                PDEmbeddedFile embeddedFile = new PDEmbeddedFile(document, input);
                embeddedFile.setSubtype("text/xml");
                specification.setEmbeddedFile(embeddedFile);
                specification.setEmbeddedFileUnicode(embeddedFile);
            }
            PDEmbeddedFilesNameTreeNode embeddedFiles = new PDEmbeddedFilesNameTreeNode();
            embeddedFiles.setNames(Map.of("factur-x.xml", specification));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(embeddedFiles);
            document.getDocumentCatalog().setNames(names);
            COSArray associatedFiles = new COSArray();
            associatedFiles.add(specification.getCOSObject());
            document.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), associatedFiles);
            document.save(pdf.toFile());
        }
        return pdf;
    }

    private String invoiceXml(String invoiceId) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>%s</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime><udt:DateTimeString format="102">20260622</udt:DateTimeString></ram:IssueDateTime>
              </rsm:ExchangedDocument>
              <rsm:SupplyChainTradeTransaction>
                <ram:IncludedSupplyChainTradeLineItem>
                  <ram:AssociatedDocumentLineDocument><ram:LineID>1</ram:LineID></ram:AssociatedDocumentLineDocument>
                  <ram:SpecifiedTradeProduct><ram:Name>Consulting service</ram:Name></ram:SpecifiedTradeProduct>
                  <ram:SpecifiedLineTradeAgreement>
                    <ram:GrossPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:GrossPriceProductTradePrice>
                    <ram:NetPriceProductTradePrice><ram:ChargeAmount>100.00</ram:ChargeAmount></ram:NetPriceProductTradePrice>
                  </ram:SpecifiedLineTradeAgreement>
                  <ram:SpecifiedLineTradeDelivery><ram:BilledQuantity unitCode="C62">1</ram:BilledQuantity></ram:SpecifiedLineTradeDelivery>
                  <ram:SpecifiedLineTradeSettlement>
                    <ram:ApplicableTradeTax><ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>S</ram:CategoryCode><ram:RateApplicablePercent>20.00</ram:RateApplicablePercent></ram:ApplicableTradeTax>
                    <ram:SpecifiedTradeSettlementLineMonetarySummation><ram:LineTotalAmount>100.00</ram:LineTotalAmount></ram:SpecifiedTradeSettlementLineMonetarySummation>
                  </ram:SpecifiedLineTradeSettlement>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty><ram:ID>SELLER-PRIVATE</ram:ID><ram:Name>Seller</ram:Name><ram:PostalTradeAddress><ram:PostcodeCode>10000</ram:PostcodeCode><ram:LineOne>Seller Street 1</ram:LineOne><ram:CityName>Berlin</ram:CityName><ram:CountryID>DE</ram:CountryID></ram:PostalTradeAddress><ram:SpecifiedTaxRegistration><ram:ID schemeID="VA">DE123456789</ram:ID></ram:SpecifiedTaxRegistration></ram:SellerTradeParty>
                  <ram:BuyerTradeParty><ram:ID>BUYER-PRIVATE</ram:ID><ram:Name>Buyer</ram:Name><ram:PostalTradeAddress><ram:PostcodeCode>75001</ram:PostcodeCode><ram:LineOne>Buyer Street 2</ram:LineOne><ram:CityName>Paris</ram:CityName><ram:CountryID>FR</ram:CountryID></ram:PostalTradeAddress></ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeDelivery>
                  <ram:ShipToTradeParty><ram:ID>DELIVERY-PRIVATE</ram:ID><ram:Name>Delivery location</ram:Name><ram:PostalTradeAddress><ram:PostcodeCode>75002</ram:PostcodeCode><ram:LineOne>Delivery Street 3</ram:LineOne><ram:CityName>Paris</ram:CityName><ram:CountryID>FR</ram:CountryID></ram:PostalTradeAddress></ram:ShipToTradeParty>
                  <ram:ActualDeliverySupplyChainEvent><ram:OccurrenceDateTime><udt:DateTimeString format="102">20260622</udt:DateTimeString></ram:OccurrenceDateTime></ram:ActualDeliverySupplyChainEvent>
                </ram:ApplicableHeaderTradeDelivery>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:PayeeTradeParty><ram:ID>PAYEE-PRIVATE</ram:ID><ram:Name>Payee</ram:Name></ram:PayeeTradeParty>
                  <ram:ApplicableTradeTax><ram:CalculatedAmount>20.00</ram:CalculatedAmount><ram:TypeCode>VAT</ram:TypeCode><ram:BasisAmount>100.00</ram:BasisAmount><ram:CategoryCode>S</ram:CategoryCode><ram:RateApplicablePercent>20.00</ram:RateApplicablePercent></ram:ApplicableTradeTax>
                  <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                    <ram:LineTotalAmount>100.00</ram:LineTotalAmount>
                    <ram:TaxBasisTotalAmount>100.00</ram:TaxBasisTotalAmount>
                    <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
                    <ram:GrandTotalAmount>120.00</ram:GrandTotalAmount>
                    <ram:DuePayableAmount>120.00</ram:DuePayableAmount>
                  </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                </ram:ApplicableHeaderTradeSettlement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """.formatted(invoiceId);
    }
}

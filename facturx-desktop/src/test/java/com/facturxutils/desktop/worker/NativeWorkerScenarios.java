package com.facturxutils.desktop.worker;

import com.facturxutils.core.FacturxService;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.RuleSetVersions;
import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.text.PDFTextStripper;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromA3;

/**
 * Every worker operation over a broad, synthetic input set. The same list
 * feeds the native-versus-JVM equivalence test and the tracing-agent run that
 * records the reachability metadata of the native worker, so a code path the
 * metadata needs is a path this list exercises. Inputs are generated or come
 * from the anonymised repository sample; nothing here is customer data.
 */
final class NativeWorkerScenarios {
    /** One worker invocation: the request plus optional path-backed payloads. */
    record Scenario(String name, WorkerRequest request, Path inputPath, Path sourcePdf) {
    }

    private static final int MAX_PDF_PAGES = 1_000;
    private static final String SAMPLE = "/samples/france-ctc-regression-anonymized-ubl.xml";
    private static final String UAE_SAMPLE = "/samples/pint-ae-invoice.xml";
    private static final String PEPPOL_BIS_3 =
        "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
    private static final String FLUX1_GUIDELINE = "urn.cpro.gouv.fr:1p0:einvoicingextract#";

    private final FacturxService service = new FacturxService();
    private final Path work;
    private final List<Scenario> scenarios = new ArrayList<>();
    private final Path fixtureDirectory;

    private NativeWorkerScenarios(Path work, Path fixtureDirectory) {
        this.work = work;
        this.fixtureDirectory = fixtureDirectory;
    }

    /**
     * Build the scenario list in {@code work}. {@code network} adds the
     * TEST-environment Peppol lookups and Directory searches; {@code fixtureDirectory} may hold extra
     * local PDFs (never committed) and may be null.
     */
    static List<Scenario> build(Path work, boolean network, Path fixtureDirectory) throws Exception {
        Files.createDirectories(work);
        NativeWorkerScenarios builder = new NativeWorkerScenarios(work, fixtureDirectory);
        builder.addXmlScenarios();
        builder.addConversionScenarios();
        builder.addPdfScenarios();
        builder.addOfflineDirectoryScenarios();
        if (network) {
            builder.addPeppolScenarios();
        }
        return List.copyOf(builder.scenarios);
    }

    // ---------------------------------------------------------------- XML

    private void addXmlScenarios() throws Exception {
        String ubl = new String(sample(), StandardCharsets.UTF_8);
        byte[] ublBytes = ubl.getBytes(StandardCharsets.UTF_8);
        byte[] cii = service.convertUblToCiiContent(Path.of("sample.xml"), ublBytes).xml();
        String ciiText = new String(cii, StandardCharsets.UTF_8);

        for (ValidationProfile profile : ValidationProfile.values()) {
            String p = profile.name().toLowerCase();
            xml("validate-ubl-peppol-" + p, WorkerOperation.VALIDATE_XML, ublBytes, profile);
            xml("validate-cii-" + p, WorkerOperation.VALIDATE_XML, cii, profile);
            xml("validate-ubl-xrechnung-" + p, WorkerOperation.VALIDATE_XML,
                ubl.replace(PEPPOL_BIS_3,
                    "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0")
                    .getBytes(StandardCharsets.UTF_8), profile);
            xml("validate-ubl-en16931-" + p, WorkerOperation.VALIDATE_XML,
                ubl.replace(PEPPOL_BIS_3, "urn:cen.eu:en16931:2017").getBytes(StandardCharsets.UTF_8),
                profile);
            xml("validate-ubl-utf16-" + p, WorkerOperation.VALIDATE_XML,
                utf16(ubl), profile);
            for (String guideline : List.of("minimum", "basicwl", "basic", "en16931", "extended")) {
                xml("validate-cii-facturx-" + guideline + "-" + p, WorkerOperation.VALIDATE_XML,
                    withCiiGuideline(ciiText, "urn:factur-x.eu:1p0:" + guideline)
                        .getBytes(StandardCharsets.UTF_8), profile);
            }
            xml("validate-cii-xrechnung-" + p, WorkerOperation.VALIDATE_XML,
                withCiiGuideline(ciiText,
                    "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0")
                    .getBytes(StandardCharsets.UTF_8), profile);
            xml("validate-flux1-cii-base-" + p, WorkerOperation.VALIDATE_XML, flux1Cii("Base"), profile);
            xml("validate-flux1-ubl-full-" + p, WorkerOperation.VALIDATE_XML, flux1Ubl("Full"), profile);
            // Complete invoices labelled as Flux 1: both syntaxes and both trajectories.
            for (String trajectory : List.of("Base", "Full")) {
                String t = trajectory.toLowerCase();
                xml("validate-flux1-sample-cii-" + t + "-" + p, WorkerOperation.VALIDATE_XML,
                    withCiiGuideline(ciiText, FLUX1_GUIDELINE + trajectory).getBytes(StandardCharsets.UTF_8),
                    profile);
                xml("validate-flux1-sample-ubl-" + t + "-" + p, WorkerOperation.VALIDATE_XML,
                    ubl.replace(PEPPOL_BIS_3, FLUX1_GUIDELINE + trajectory).getBytes(StandardCharsets.UTF_8),
                    profile);
            }
            xml("validate-flux10-" + p, WorkerOperation.VALIDATE_XML, flux10(), profile);
            xml("validate-malformed-" + p, WorkerOperation.VALIDATE_XML,
                "<broken>".getBytes(StandardCharsets.UTF_8), profile);
            xml("validate-empty-" + p, WorkerOperation.VALIDATE_XML, new byte[0], profile);
            xml("validate-not-an-invoice-" + p, WorkerOperation.VALIDATE_XML,
                "<root xmlns=\"urn:example\"><child/></root>".getBytes(StandardCharsets.UTF_8), profile);
            xml("validate-xxe-doctype-" + p, WorkerOperation.VALIDATE_XML, xxe(), profile);
        }
        // XML that breaks only its schema: the XSD error, its element and the note about the skipped rules.
        for (ValidationProfile profile : ValidationProfile.values()) {
            String p = profile.name().toLowerCase();
            xml("validate-xsd-error-ubl-" + p, WorkerOperation.VALIDATE_XML,
                ubl.replaceFirst("</cbc:CustomizationID>", "$0<cbc:Unknown>x</cbc:Unknown>")
                    .getBytes(StandardCharsets.UTF_8), profile);
            xml("validate-xsd-error-cii-" + p, WorkerOperation.VALIDATE_XML,
                ciiText.replaceFirst("<rsm:ExchangedDocument>", "$0<ram:Unknown>x</ram:Unknown>")
                    .getBytes(StandardCharsets.UTF_8), profile);
        }
        // The national rule sets, each chosen from BT-24.
        String cius = "urn:cen.eu:en16931:2017#compliant#";
        Map.of("nl", cius + "urn:fdc:nen.nl:nlcius:v1.0",
            "ro", cius + "urn:efactura.mfinante.ro:CIUS-RO:1.0.1",
            "hr", cius + "urn:mfin.gov.hr:cius-2025:1.0#conformant#urn:mfin.gov.hr:ext-2025:1.0",
            "rs", cius + "urn:mfin.gov.rs:srbdt:2022").forEach((country, specification) ->
                xml("validate-ubl-national-" + country, WorkerOperation.VALIDATE_XML,
                    ubl.replace(PEPPOL_BIS_3, specification).getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT));
        xml("validate-cii-national-nl", WorkerOperation.VALIDATE_XML,
            withCiiGuideline(ciiText, cius + "urn:fdc:nen.nl:nlcius:v1.0").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        // The United Arab Emirates: rules of their own, extra terms on the pages, placeholders in the copy.
        byte[] uae = resource(UAE_SAMPLE);
        xml("validate-ubl-national-ae", WorkerOperation.VALIDATE_XML, uae, ValidationProfile.DEFAULT);
        xml("validate-ubl-national-ae-broken", WorkerOperation.VALIDATE_XML,
            new String(uae, StandardCharsets.UTF_8).replace("199999999100003", "123").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-ubl-national-ae", WorkerOperation.VISUALIZE_XML_TO_PDF, uae, ValidationProfile.DEFAULT);
        xml("anonymize-ubl-national-ae", WorkerOperation.ANONYMIZE_XML, uae, ValidationProfile.DEFAULT);
        xml("convert-ubl-national-ae-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, uae, ValidationProfile.DEFAULT);
        // The 2026 edition is read with its own UBL 2.5 and CII D25A classes.
        xml("visualize-ubl-en16931-2026", WorkerOperation.VISUALIZE_XML_TO_PDF,
            ubl.replace(PEPPOL_BIS_3, "urn:cen.eu:en16931:2026").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-cii-en16931-2026", WorkerOperation.VISUALIZE_XML_TO_PDF,
            withCiiGuideline(ciiText, "urn:cen.eu:en16931:2026").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-flux1-sample-cii", WorkerOperation.VISUALIZE_XML_TO_PDF,
            withCiiGuideline(ciiText, FLUX1_GUIDELINE + "Full").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-flux1-sample-ubl", WorkerOperation.VISUALIZE_XML_TO_PDF,
            ubl.replace(PEPPOL_BIS_3, FLUX1_GUIDELINE + "Full").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-ubl", WorkerOperation.VISUALIZE_XML_TO_PDF, ublBytes, ValidationProfile.DEFAULT);
        xml("visualize-cii", WorkerOperation.VISUALIZE_XML_TO_PDF, cii, ValidationProfile.DEFAULT);
        // The hardened parser never processes XInclude, so the element stays in the note as an unknown
        // child. It must neither fetch anything nor stop the rendering on the native worker.
        xml("visualize-xinclude-note", WorkerOperation.VISUALIZE_XML_TO_PDF,
            withXincludeNote(ciiText).getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        xml("visualize-ubl-utf16", WorkerOperation.VISUALIZE_XML_TO_PDF, utf16(ubl),
            ValidationProfile.DEFAULT);
        xml("visualize-malformed", WorkerOperation.VISUALIZE_XML_TO_PDF,
            "<broken>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        xml("visualize-not-an-invoice", WorkerOperation.VISUALIZE_XML_TO_PDF,
            "<root/>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        // Path-backed payload, as the desktop sends a file it opened.
        Path samplePath = work.resolve("path-backed-sample.xml");
        Files.write(samplePath, ublBytes);
        scenarios.add(new Scenario("validate-ubl-path-backed",
            new WorkerRequest(WorkerOperation.VALIDATE_XML, new byte[0], null, "path-backed-sample.xml",
                "path-backed-sample.xml", ValidationProfile.FRANCE_CTC), samplePath, null));
    }

    private void addConversionScenarios() throws Exception {
        String ubl = new String(sample(), StandardCharsets.UTF_8);
        byte[] ublBytes = ubl.getBytes(StandardCharsets.UTF_8);
        byte[] cii = service.convertUblToCiiContent(Path.of("sample.xml"), ublBytes).xml();
        xml("convert-ubl-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, ublBytes, ValidationProfile.DEFAULT);
        xml("convert-cii-to-ubl", WorkerOperation.CONVERT_CII_TO_UBL, cii, ValidationProfile.DEFAULT);
        xml("convert-ubl-utf16-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, utf16(ubl),
            ValidationProfile.DEFAULT);
        xml("convert-malformed-to-cii", WorkerOperation.CONVERT_UBL_TO_CII,
            "<broken>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        xml("convert-cii-as-ubl", WorkerOperation.CONVERT_UBL_TO_CII, cii, ValidationProfile.DEFAULT);
        xml("convert-ubl-as-cii", WorkerOperation.CONVERT_CII_TO_UBL, ublBytes, ValidationProfile.DEFAULT);
        xml("convert-xxe-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, xxe(), ValidationProfile.DEFAULT);
        // JAXB touches only the elements a document contains, so convert a second invoice with a
        // different element set (document-level allowance, line details) in both directions.
        byte[] richCii = InvoiceWorkerClientTest.validInvoiceXml("NATIVE-RICH").getBytes(StandardCharsets.UTF_8);
        byte[] richUbl = service.convertCiiToUblContent(Path.of("rich.xml"), richCii).xml();
        xml("convert-rich-cii-to-ubl", WorkerOperation.CONVERT_CII_TO_UBL, richCii, ValidationProfile.DEFAULT);
        xml("convert-rich-ubl-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, richUbl, ValidationProfile.DEFAULT);
        xml("validate-rich-cii", WorkerOperation.VALIDATE_XML, richCii, ValidationProfile.FRANCE_CTC);
        xml("validate-rich-ubl", WorkerOperation.VALIDATE_XML, richUbl, ValidationProfile.FRANCE_CTC);
        xml("visualize-rich-ubl", WorkerOperation.VISUALIZE_XML_TO_PDF, richUbl, ValidationProfile.DEFAULT);
        // The pages in the other languages of the desktop: own labels, phlox's labels, dates, units and countries.
        for (String language : List.of("fr", "de", "es", "nl")) {
            pages("visualize-rich-ubl-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF, richUbl, language);
            pages("visualize-cii-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF, cii, language);
            pages("visualize-ubl-national-ae-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF, resource(UAE_SAMPLE),
                language);
            pages("rich-cii-to-facturx-" + language, WorkerOperation.CONVERT_TO_FACTURX, richCii, language);
        }
        addAnonymizationScenarios(ublBytes, cii, richCii, richUbl);
        addCreditNoteScenarios(ubl);
        addForeignTextScenario(ubl);
        addTestInvoiceScenarios();
    }

    private String nationalTestInvoice(TestInvoice.Country country, TestInvoice.Format format) {
        return new String(service.createTestInvoice(new TestInvoice(country, format, TestInvoice.Process.NONE, false,
            "WORKER-1", LocalDate.of(2026, 12, 8), null, null, country.sampleLines(), List.of())), StandardCharsets.UTF_8);
    }

    /** File > New test invoice: every format, as an invoice with a discount and a charge and as a credit note. */
    private void addTestInvoiceScenarios() {
        LocalDate date = LocalDate.of(2026, 12, 8);
        List<TestInvoice.Format> done = new ArrayList<>();
        for (TestInvoice.Country country : TestInvoice.Country.values()) {
            for (TestInvoice.Format format : country.formats()) {
                if (done.contains(format)) {
                    continue;
                }
                done.add(format);
                for (boolean creditNote : List.of(false, true)) {
                    byte[] ubl = service.createTestInvoice(new TestInvoice(country, format,
                        TestInvoice.processes(country, format, creditNote).getFirst(), creditNote, "TEST-1", date,
                        "TEST-0", date, country.sampleLines(), List.of(
                            new TestInvoice.Adjustment(false, 0, new BigDecimal("50.00"), null),
                            new TestInvoice.Adjustment(true, TestInvoice.Adjustment.WHOLE_INVOICE,
                                new BigDecimal("15.00"), country.vatRates().getFirst()))));
                    String name = "test-" + format.name().toLowerCase() + (creditNote ? "-creditnote" : "-invoice");
                    switch (format.container()) {
                        case UBL, EBINTERFACE, FATTURAPA, KSEF -> xml(name + "-validate", WorkerOperation.VALIDATE_XML, ubl, format.validationProfile());
                        case CII -> xml(name + "-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, ubl,
                            ValidationProfile.DEFAULT);
                        case PDF -> xml(name + "-to-facturx", WorkerOperation.CONVERT_TO_FACTURX, ubl,
                            ValidationProfile.DEFAULT);
                    }
                }
            }
        }
        // ebInterface: each version has a schema of its own, and the findings of the Austrian rules.
        TestInvoice.Country austria = TestInvoice.Country.AUSTRIA;
        String ebInterface = new String(service.createTestInvoice(new TestInvoice(austria,
            TestInvoice.Format.EBINTERFACE, TestInvoice.Process.NONE, false, "WORKER-AT", LocalDate.of(2026, 12, 8),
            null, null, austria.sampleLines(), List.of())), StandardCharsets.UTF_8).replace("Z01:", "");
        for (String version : List.of("4p2", "4p3", "5p0", "6p0", "6p1")) {
            xml("ebinterface-" + version, WorkerOperation.VALIDATE_XML,
                ebInterface.replace("schema/6p1/", "schema/" + version + "/").replaceFirst("<Email>.*</Email>", "")
                    .getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        }
        // FatturaPA and KSeF: a finding of each portal, and the versions with a schema of their own or none.
        String fatturaPa = nationalTestInvoice(TestInvoice.Country.ITALY, TestInvoice.Format.FATTURAPA);
        for (String version : List.of("1.2.2", "1.2.3", "1.2.4")) {
            scenarios.add(new Scenario("fatturapa-" + version, new WorkerRequest(WorkerOperation.VALIDATE_XML,
                fatturaPa.replace(">0000000<", ">ABC123<").getBytes(StandardCharsets.UTF_8), null, "invoice.xml",
                "invoice.xml", ValidationProfile.DEFAULT, version), null, null));
        }
        xml("fatturapa-schema-error", WorkerOperation.VALIDATE_XML,
            fatturaPa.replace(">TD01<", ">TD99<").getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        String ksef = nationalTestInvoice(TestInvoice.Country.POLAND, TestInvoice.Format.KSEF).replace(">9999999976<", ">9999999977<");
        for (String namespace : List.of("2025/06/25/13775", "2023/06/29/12648", "2021/11/29/11089")) {
            xml("ksef-" + namespace.substring(0, 4), WorkerOperation.VALIDATE_XML,
                ksef.replace("2025/06/25/13775", namespace).getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        }
        // The pages of the three formats, a FatturaPA file of two invoices, and a version that is not drawn.
        for (String language : List.of("en", "fr", "de", "es", "nl")) {
            pages("visualize-ebinterface-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF,
                ebInterface.getBytes(StandardCharsets.UTF_8), language);
            pages("visualize-fatturapa-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF,
                fatturaPa.getBytes(StandardCharsets.UTF_8), language);
            pages("visualize-ksef-" + language, WorkerOperation.VISUALIZE_XML_TO_PDF,
                ksef.getBytes(StandardCharsets.UTF_8), language);
        }
        String body = fatturaPa.substring(fatturaPa.indexOf("<FatturaElettronicaBody>"), fatturaPa.indexOf("</p:FatturaElettronica>"));
        xml("visualize-fatturapa-lot", WorkerOperation.VISUALIZE_XML_TO_PDF,
            fatturaPa.replace("</p:FatturaElettronica>", body + "</p:FatturaElettronica>").getBytes(StandardCharsets.UTF_8),
            ValidationProfile.DEFAULT);
        xml("visualize-ebinterface-4p2", WorkerOperation.VISUALIZE_XML_TO_PDF,
            ebInterface.replace("schema/6p1/", "schema/4p2/").getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        // Convert > To Factur-X PDF of other sources: a CII and a UBL whose specification the PDF does not keep.
        TestInvoice.Country belgium = TestInvoice.Country.BELGIUM;
        byte[] peppol = service.createTestInvoice(new TestInvoice(belgium, TestInvoice.Format.PEPPOL_BIS,
            TestInvoice.processes(belgium, TestInvoice.Format.PEPPOL_BIS, false).getFirst(), false, "WORKER-PDF",
            LocalDate.of(2026, 12, 8), null, null, belgium.sampleLines(), List.of()));
        xml("ubl-peppol-to-facturx", WorkerOperation.CONVERT_TO_FACTURX, peppol, ValidationProfile.DEFAULT);
        xml("cii-peppol-to-facturx", WorkerOperation.CONVERT_TO_FACTURX,
            service.convertUblToCiiContent(Path.of("sample.xml"), peppol).xml(), ValidationProfile.DEFAULT);
        xml("test-malformed-to-facturx", WorkerOperation.CONVERT_TO_FACTURX,
            "<broken>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        // Convert > To ZUGFeRD XRECHNUNG PDF: a German Peppol invoice qualifies; the Belgian one is refused with the
        // XRechnung rules it fails, and an extension is refused for its specification.
        TestInvoice.Country germany = TestInvoice.Country.GERMANY;
        byte[] germanPeppol = service.createTestInvoice(new TestInvoice(germany, TestInvoice.Format.PEPPOL_BIS,
            TestInvoice.processes(germany, TestInvoice.Format.PEPPOL_BIS, false).getFirst(), false, "WORKER-XR",
            LocalDate.of(2026, 12, 8), null, null, germany.sampleLines(), List.of()));
        xml("ubl-peppol-de-to-xrechnung-pdf", WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG, germanPeppol,
            ValidationProfile.DEFAULT);
        xml("cii-peppol-de-to-xrechnung-pdf", WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG,
            service.convertUblToCiiContent(Path.of("sample.xml"), germanPeppol).xml(), ValidationProfile.DEFAULT);
        // Validate > France CTC with Select version: the France CTC layer runs the chosen release.
        // (An unknown release is left to the unit tests: its message lists the packaged releases, which the
        // test class path and the native build do not share.)
        for (String release : List.of("1.3.1")) {
            scenarios.add(new Scenario("ubl-peppol-france-ctc-" + release, new WorkerRequest(
                WorkerOperation.VALIDATE_XML, peppol, null, "invoice.xml", "invoice.xml",
                ValidationProfile.FRANCE_CTC, release), null, null));
        }
        xml("ubl-peppol-be-to-xrechnung-pdf", WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG,
            new String(peppol, StandardCharsets.UTF_8).replaceFirst("<cbc:BuyerReference>[^<]*</cbc:BuyerReference>", "")
                .getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
    }

    // ---------------------------------------------------------------- PDF

    private void addPdfScenarios() throws Exception {
        byte[] ublBytes = sample();
        byte[] cii = service.convertUblToCiiContent(Path.of("sample.xml"), ublBytes).xml();

        Path plain = work.resolve("plain.pdf");
        try (PDDocument document = new PDDocument()) {
            addMarkedPage(document);
            document.save(plain.toFile());
        }
        pdf("inspect-pdf-without-attachment", WorkerOperation.INSPECT_PDF, Files.readAllBytes(plain));
        pdf("validate-pdf-without-attachment", WorkerOperation.VALIDATE_PDF, Files.readAllBytes(plain));
        pdf("validate-pdf-without-attachment-ctc", WorkerOperation.VALIDATE_PDF,
            Files.readAllBytes(plain), ValidationProfile.FRANCE_CTC);

        List<Path> facturx = new ArrayList<>();
        for (String profile : List.of("EN16931", "BASICWL", "EXTENDED")) {
            Path pdf = createFacturxPdf(plain, cii, profile, profile.toLowerCase() + ".pdf");
            if (pdf == null) {
                continue;
            }
            facturx.add(pdf);
            byte[] bytes = Files.readAllBytes(pdf);
            String key = profile.toLowerCase();
            pdf("inspect-facturx-" + key, WorkerOperation.INSPECT_PDF, bytes);
            pdf("validate-facturx-" + key, WorkerOperation.VALIDATE_PDF, bytes);
            pdf("validate-facturx-ctc-" + key, WorkerOperation.VALIDATE_PDF, bytes,
                ValidationProfile.FRANCE_CTC);
            scenarios.add(new Scenario("validate-facturx-path-backed-" + key,
                pdfRequest(WorkerOperation.VALIDATE_PDF, new byte[0], pdf.getFileName().toString(),
                    ValidationProfile.DEFAULT), pdf, null));
            scenarios.add(new Scenario("validate-xml-facturx-" + key,
                new WorkerRequest(WorkerOperation.VALIDATE_XML_FACTURX, cii, null, "factur-x.xml",
                    "factur-x.xml", ValidationProfile.DEFAULT), null, pdf));
            scenarios.add(new Scenario("validate-xml-facturx-ctc-" + key,
                new WorkerRequest(WorkerOperation.VALIDATE_XML_FACTURX, cii, null, "factur-x.xml",
                    "factur-x.xml", ValidationProfile.FRANCE_CTC), null, pdf));
        }
        scenarios.add(new Scenario("validate-xml-facturx-without-pdf",
            new WorkerRequest(WorkerOperation.VALIDATE_XML_FACTURX, cii, null, "factur-x.xml",
                "factur-x.xml", ValidationProfile.DEFAULT), null, null));

        if (!facturx.isEmpty()) {
            Path source = facturx.getFirst();
            Path signed = addPlaceholderSignature(source);
            pdf("inspect-signed-pdf", WorkerOperation.INSPECT_PDF, Files.readAllBytes(signed));
            pdf("validate-signed-pdf", WorkerOperation.VALIDATE_PDF, Files.readAllBytes(signed));
            for (String label : List.of("rc4-128", "aes-256")) {
                Path encrypted = encrypt(source, label);
                pdf("inspect-encrypted-" + label, WorkerOperation.INSPECT_PDF, Files.readAllBytes(encrypted));
                pdf("validate-encrypted-" + label, WorkerOperation.VALIDATE_PDF,
                    Files.readAllBytes(encrypted));
            }
            byte[] whole = Files.readAllBytes(source);
            byte[] truncated = java.util.Arrays.copyOf(whole, whole.length / 2);
            pdf("inspect-truncated-pdf", WorkerOperation.INSPECT_PDF, truncated);
            pdf("validate-truncated-pdf", WorkerOperation.VALIDATE_PDF, truncated);
        }
        // The anonymised France CTC sample as a PDF produced by the visualizer.
        pdf("validate-visualizer-pdf", WorkerOperation.VALIDATE_PDF, service.visualizeXmlIntoPdf(cii));
        pdf("inspect-visualizer-pdf", WorkerOperation.INSPECT_PDF, service.visualizeXmlIntoPdf(cii));
        pdf("inspect-not-a-pdf", WorkerOperation.INSPECT_PDF, "not a pdf".getBytes(StandardCharsets.UTF_8));
        pdf("validate-not-a-pdf", WorkerOperation.VALIDATE_PDF, "not a pdf".getBytes(StandardCharsets.UTF_8));
        pdf("validate-empty-pdf", WorkerOperation.VALIDATE_PDF, new byte[0]);

        Path many = work.resolve("too-many-pages.pdf");
        try (PDDocument document = new PDDocument()) {
            for (int index = 0; index <= MAX_PDF_PAGES; index++) {
                document.addPage(new PDPage());
            }
            document.save(many.toFile());
        }
        scenarios.add(new Scenario("inspect-too-many-pages",
            pdfRequest(WorkerOperation.INSPECT_PDF, new byte[0], "too-many-pages.pdf",
                ValidationProfile.DEFAULT), many, null));
        scenarios.add(new Scenario("validate-too-many-pages",
            pdfRequest(WorkerOperation.VALIDATE_PDF, new byte[0], "too-many-pages.pdf",
                ValidationProfile.DEFAULT), many, null));

        // Local official samples, when the developer has them (they are never committed).
        if (fixtureDirectory != null) {
            for (String name : List.of("official-en16931-sample.pdf", "official-extended-sample.pdf")) {
                Path fixture = fixtureDirectory.resolve(name);
                if (!Files.isRegularFile(fixture)) {
                    continue;
                }
                byte[] bytes = Files.readAllBytes(fixture);
                String key = name.replace(".pdf", "");
                pdf("inspect-" + key, WorkerOperation.INSPECT_PDF, bytes);
                pdf("validate-" + key, WorkerOperation.VALIDATE_PDF, bytes);
                pdf("validate-ctc-" + key, WorkerOperation.VALIDATE_PDF, bytes, ValidationProfile.FRANCE_CTC);
                byte[] embedded = service.extractPrimaryXml(fixture);
                scenarios.add(new Scenario("validate-xml-facturx-" + key,
                    new WorkerRequest(WorkerOperation.VALIDATE_XML_FACTURX, embedded, null,
                        "factur-x.xml", "factur-x.xml", ValidationProfile.DEFAULT), null, fixture));
                // The official samples carry many more CII elements than the synthetic invoices.
                xml("convert-cii-to-ubl-" + key, WorkerOperation.CONVERT_CII_TO_UBL, embedded,
                    ValidationProfile.DEFAULT);
                xml("visualize-" + key, WorkerOperation.VISUALIZE_XML_TO_PDF, embedded, ValidationProfile.DEFAULT);
                byte[] embeddedUbl;
                try {
                    embeddedUbl = service.convertCiiToUblContent(Path.of("official.xml"), embedded).xml();
                } catch (com.facturxutils.core.FacturxException exception) {
                    embeddedUbl = new byte[0];
                }
                if (embeddedUbl.length > 0) {
                    xml("convert-ubl-to-cii-" + key, WorkerOperation.CONVERT_UBL_TO_CII, embeddedUbl,
                        ValidationProfile.DEFAULT);
                    xml("validate-ubl-" + key, WorkerOperation.VALIDATE_XML, embeddedUbl,
                        ValidationProfile.FRANCE_CTC);
                }
            }
        }
    }

    // ------------------------------------------------------------- Peppol

    private void addPeppolScenarios() throws Exception {
        peppol("peppol-lookup-test-unregistered", new PeppolParticipantId("0208", "0000000097"));
        peppol("peppol-lookup-test-registered", new PeppolParticipantId("9915", "test"));
        scenarios.add(new Scenario("peppol-lookup-malformed-request",
            new WorkerRequest(WorkerOperation.PEPPOL_LOOKUP, new byte[] {1, 2, 3}, null, "lookup.bin",
                "lookup.bin", ValidationProfile.DEFAULT), null, null));
        // The Directory search: the search client, the hardened parse of the answer and the result codec.
        directory("peppol-directory-search-test", new PeppolDirectoryQuery("test", "BE", false, 0));
        directory("peppol-directory-search-test-billing", new PeppolDirectoryQuery("peppol", "", true, 0));
        scenarios.add(new Scenario("check-for-updates", new WorkerRequest(WorkerOperation.CHECK_FOR_UPDATES, null, null,
            "update.txt", "update.txt", ValidationProfile.DEFAULT), null, null));
    }

    /** A Directory request the worker must refuse before any network access: runs offline too. */
    private void addOfflineDirectoryScenarios() {
        scenarios.add(new Scenario("peppol-directory-malformed-request",
            new WorkerRequest(WorkerOperation.PEPPOL_DIRECTORY_SEARCH, new byte[] {1, 2, 3}, null, "search.bin",
                "search.bin", ValidationProfile.DEFAULT), null, null));
    }

    private void directory(String name, PeppolDirectoryQuery query) throws IOException {
        byte[] encoded = WorkerDirectorySearches.encodeRequest(List.of(
            new WorkerDirectorySearches.Search(query, PeppolEnvironment.TEST)));
        scenarios.add(new Scenario(name, new WorkerRequest(WorkerOperation.PEPPOL_DIRECTORY_SEARCH, encoded, null,
            "search.bin", "search.bin", ValidationProfile.DEFAULT), null, null));
    }

    private void peppol(String name, PeppolParticipantId participant) throws IOException {
        byte[] encoded = WorkerPeppolLookups.encodeRequest(List.of(
            new WorkerPeppolLookups.Lookup(participant, PeppolEnvironment.TEST)));
        scenarios.add(new Scenario(name, new WorkerRequest(WorkerOperation.PEPPOL_LOOKUP, encoded, null,
            "lookup.bin", "lookup.bin", ValidationProfile.DEFAULT), null, null));
    }

    /**
     * UBL 2.1 credit notes use their own JAXB package, which an invoice-only trace never loads: the
     * native worker failed on them while the JVM worker did not.
     */
    /** Both anonymization operations, on each syntax and on input they must refuse. */
    private void addAnonymizationScenarios(byte[] ubl, byte[] cii, byte[] richCii, byte[] richUbl) throws Exception {
        xml("anonymize-ubl", WorkerOperation.ANONYMIZE_XML, ubl, ValidationProfile.DEFAULT);
        xml("anonymize-cii", WorkerOperation.ANONYMIZE_XML, cii, ValidationProfile.DEFAULT);
        xml("anonymize-rich-cii", WorkerOperation.ANONYMIZE_XML, richCii, ValidationProfile.DEFAULT);
        xml("anonymize-rich-ubl", WorkerOperation.ANONYMIZE_XML, richUbl, ValidationProfile.DEFAULT);
        xml("anonymize-cii-to-facturx", WorkerOperation.ANONYMIZE_TO_FACTURX, cii, ValidationProfile.DEFAULT);
        xml("anonymize-rich-cii-to-facturx", WorkerOperation.ANONYMIZE_TO_FACTURX, richCii,
            ValidationProfile.DEFAULT);
        xml("anonymize-ubl-to-facturx", WorkerOperation.ANONYMIZE_TO_FACTURX, ubl, ValidationProfile.DEFAULT);
        xml("anonymize-malformed", WorkerOperation.ANONYMIZE_XML,
            "<broken>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        xml("anonymize-not-an-invoice", WorkerOperation.ANONYMIZE_XML,
            "<root xmlns=\"urn:example\"/>".getBytes(StandardCharsets.UTF_8), ValidationProfile.DEFAULT);
        xml("anonymize-xxe", WorkerOperation.ANONYMIZE_XML, xxe(), ValidationProfile.DEFAULT);
    }

    private void addCreditNoteScenarios(String ublInvoice) throws Exception {
        byte[] credit = ublInvoice.replace("Invoice-2", "CreditNote-2")
            .replace("<Invoice ", "<CreditNote ").replace("</Invoice>", "</CreditNote>")
            .replace("InvoiceLine", "CreditNoteLine").replace("InvoicedQuantity", "CreditedQuantity")
            .replace("InvoiceTypeCode", "CreditNoteTypeCode")
            // A credit note has no document-level due date; keep it schema-valid.
            .replaceAll("\\s*<(\\w+:)?DueDate>[^<]*</(\\w+:)?DueDate>", "")
            .getBytes(StandardCharsets.UTF_8);
        for (ValidationProfile profile : ValidationProfile.values()) {
            xml("validate-creditnote-ubl-" + profile.name().toLowerCase(), WorkerOperation.VALIDATE_XML,
                credit, profile);
        }
        xml("convert-creditnote-ubl-to-cii", WorkerOperation.CONVERT_UBL_TO_CII, credit,
            ValidationProfile.DEFAULT);
        xml("visualize-creditnote-ubl", WorkerOperation.VISUALIZE_XML_TO_PDF, credit,
            ValidationProfile.DEFAULT);
        byte[] creditCii = service.convertUblToCiiContent(Path.of("credit.xml"), credit).xml();
        xml("convert-creditnote-cii-to-ubl", WorkerOperation.CONVERT_CII_TO_UBL, creditCii,
            ValidationProfile.DEFAULT);
    }

    /**
     * Characters that no bundled font covers make FOP raise a missing-glyph event, which creates a
     * dynamic proxy that the native image must know about.
     */
    private void addForeignTextScenario(String ublInvoice) {
        byte[] text = ublInvoice.replace("</cbc:Name>", " Đức hóa đơn français "
                + "日本語 العربية</cbc:Name>")
            .getBytes(StandardCharsets.UTF_8);
        xml("visualize-foreign-text", WorkerOperation.VISUALIZE_XML_TO_PDF, text, ValidationProfile.DEFAULT);
    }

    // ------------------------------------------------------------ helpers

    private void xml(String name, WorkerOperation operation, byte[] input, ValidationProfile profile) {
        scenarios.add(new Scenario(name, new WorkerRequest(operation, input, null, "invoice.xml",
            "invoice.xml", profile), null, null));
    }

    private void pages(String name, WorkerOperation operation, byte[] input, String language) {
        scenarios.add(new Scenario(name, new WorkerRequest(operation, input, null, "invoice.xml",
            "invoice.xml", ValidationProfile.DEFAULT).withLanguage(language), null, null));
    }

    private void pdf(String name, WorkerOperation operation, byte[] input) {
        pdf(name, operation, input, ValidationProfile.DEFAULT);
    }

    private void pdf(String name, WorkerOperation operation, byte[] input, ValidationProfile profile) {
        scenarios.add(new Scenario(name, pdfRequest(operation, input, "invoice.pdf", profile), null, null));
    }

    private static WorkerRequest pdfRequest(
        WorkerOperation operation, byte[] input, String sourceName, ValidationProfile profile) {
        return new WorkerRequest(operation, input, null, sourceName, sourceName, profile);
    }

    private static byte[] sample() throws IOException, URISyntaxException {
        return resource(SAMPLE);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream stream = NativeWorkerScenarios.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException("Missing test resource " + name);
            }
            return stream.readAllBytes();
        }
    }

    private static byte[] utf16(String text) {
        String declared = text.replaceFirst("(?i)encoding=\"utf-8\"", "encoding=\"UTF-16\"");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0xFE, (byte) 0xFF});
        out.writeBytes(declared.getBytes(StandardCharsets.UTF_16BE));
        return out.toByteArray();
    }

    private static String withCiiGuideline(String cii, String guideline) {
        return cii.replaceFirst(
            "(<ram:GuidelineSpecifiedDocumentContextParameter>\\s*<ram:ID>)[^<]*(</ram:ID>)",
            "$1" + java.util.regex.Matcher.quoteReplacement(guideline) + "$2");
    }

    private static String withXincludeNote(String cii) {
        String note = "<ram:IncludedNote><ram:Content>ref <xi:include xmlns:xi=\"http://www.w3.org/2001/XInclude\""
            + " href=\"included.txt\" parse=\"text\"/></ram:Content></ram:IncludedNote></rsm:ExchangedDocument>";
        String result = cii.replaceFirst("</rsm:ExchangedDocument>", java.util.regex.Matcher.quoteReplacement(note));
        if (result.equals(cii)) {
            throw new IllegalStateException("The CII sample has no rsm:ExchangedDocument to extend.");
        }
        return result;
    }

    private static byte[] xxe() {
        return ("<?xml version=\"1.0\"?><!DOCTYPE Invoice [<!ENTITY xxe SYSTEM \"file:///C:/Windows/win.ini\">"
            + "<!ENTITY lol \"lol\">]>"
            + "<Invoice xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:Invoice-2\">&xxe;&lol;</Invoice>")
            .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] flux1Cii(String trajectory) {
        return ("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn.cpro.gouv.fr:1p0:einvoicingextract#%s</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """).formatted(trajectory).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] flux1Ubl(String trajectory) {
        return ("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn.cpro.gouv.fr:1p0:einvoicingextract#%s</cbc:CustomizationID>
            </Invoice>
            """).formatted(trajectory).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] flux10() {
        return ("<Report><ReportDocument>"
            + "<Id>TX-1</Id>"
            + "<IssueDateTime><DateTimeString>2026-01-01T00:00:00Z</DateTimeString></IssueDateTime>"
            + "<TypeCode>10</TypeCode>"
            + "<Sender><Id schemeId=\"0002\">SENDER</Id><Name>Sender</Name><RoleCode>EMITTER</RoleCode></Sender>"
            + "<Issuer><Id schemeId=\"0002\">ISSUER</Id><Name>Issuer</Name><RoleCode>DECLARANT</RoleCode></Issuer>"
            + "</ReportDocument></Report>").getBytes(StandardCharsets.UTF_8);
    }

    private static void addMarkedPage(PDDocument document) throws IOException {
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.setNonStrokingColor(0.5f);
            content.addRect(10, 10, 20, 20);
            content.fill();
        }
    }

    /** A Factur-X PDF from Mustang, or null when Mustang refuses the profile. */
    private Path createFacturxPdf(Path source, byte[] xml, String profile, String fileName) {
        Path target = work.resolve(fileName);
        try (ZUGFeRDExporterFromA3 exporter = new ZUGFeRDExporterFromA3()) {
            exporter.load(source.toString()).setProfile(profile).setXML(xml).export(target.toString());
            return target;
        } catch (Exception | LinkageError exception) {
            System.err.println("Skipping " + fileName + ": " + exception);
            return null;
        }
    }

    private Path addPlaceholderSignature(Path source) throws IOException {
        Path signed = work.resolve("signed-" + source.getFileName());
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            COSDictionary acroForm = new COSDictionary();
            COSArray fields = new COSArray();
            COSDictionary signatureField = new COSDictionary();
            signatureField.setName(COSName.getPDFName("FT"), "Sig");
            signatureField.setString(COSName.getPDFName("T"), "Signature1");
            COSDictionary signatureValue = new COSDictionary();
            signatureValue.setName(COSName.getPDFName("Type"), "Sig");
            COSArray byteRange = new COSArray();
            byteRange.add(COSInteger.get(0));
            byteRange.add(COSInteger.get(100));
            byteRange.add(COSInteger.get(200));
            byteRange.add(COSInteger.get(300));
            signatureValue.setItem(COSName.getPDFName("ByteRange"), byteRange);
            signatureField.setItem(COSName.getPDFName("V"), signatureValue);
            fields.add(signatureField);
            acroForm.setItem(COSName.getPDFName("Fields"), fields);
            catalog.setItem(COSName.getPDFName("AcroForm"), acroForm);
            COSDictionary permissions = new COSDictionary();
            permissions.setItem(COSName.getPDFName("DocMDP"), signatureValue);
            catalog.setItem(COSName.getPDFName("Perms"), permissions);
            document.save(signed.toFile());
        }
        return signed;
    }

    private Path encrypt(Path source, String label) throws IOException {
        Path target = work.resolve("encrypted-" + label + ".pdf");
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            StandardProtectionPolicy policy = new StandardProtectionPolicy(
                "owner-secret", "", new AccessPermission());
            policy.setEncryptionKeyLength(label.equals("aes-256") ? 256 : 128);
            policy.setPreferAES(label.equals("aes-256"));
            document.protect(policy);
            document.save(target.toFile());
        }
        return target;
    }

    // -------------------------------------------------------- comparison

    private static final Pattern JOB_DIRECTORY = Pattern.compile("job-[0-9a-f-]{36}");

    /**
     * Stable digest of everything the desktop could observe: status, error code,
     * message, every validation issue with its source details and guidance, and
     * each output with its name, kind and report. PDF
     * outputs are compared by extracted text and page count, because the
     * visualizer embeds a creation date. Peppol results are compared by their
     * decoded fields, because the raw bytes carry the lookup time, and the
     * per-job directory name in PDF issue locations is masked.
     */
    /**
     * Separates the compared part of a fingerprint from the rule-set versions the reports register.
     * The native image packages only the rule-set versions the app keeps, while the JVM worker of a
     * test run sees every version on the Maven classpath, so those lists are checked with
     * {@link #difference(String, String)} (the native list contained in the JVM list) and not compared
     * as text.
     */
    static final String REGISTERED_SECTION = "\n--- registered rule-set versions ---\n";
    private static final String REGISTERED_LEAD = "Registered versions, newest first: ";
    private static final String REGISTERED_SEPARATOR = "; ";

    static String fingerprint(WorkerResult result) {
        StringBuilder text = new StringBuilder();
        List<String> registered = new ArrayList<>();
        text.append(result.status()).append('|').append(result.errorCode()).append('|')
            .append(result.message()).append('\n');
        appendIssues(text, result.validationReport(), "", registered);
        for (WorkerOutput output : result.outputs()) {
            text.append(output.name()).append('|').append(output.kind()).append('|')
                .append(outputDigest(output)).append('\n');
            if (output.kind().equals("peppol-results")) {
                try {
                    for (var lookup : WorkerPeppolLookups.decodeResults(output.bytes(), 1)) {
                        text.append("  lookup ").append(lookup.environment()).append(' ')
                            .append(lookup.status()).append(' ').append(lookup.billingCapability())
                            .append(' ').append(lookup.message()).append(' ')
                            .append(lookup.discoveryDetails()).append('\n');
                    }
                } catch (IOException exception) {
                    text.append("  undecodable lookup results: ").append(exception).append('\n');
                }
            }
            if (output.kind().equals("peppol-directory-results")) {
                // Live Directory data, searched twice (JVM, then native) and free to change in between: compared
                // by what both workers must read the same way (status, wait, page, how many results carry an ID,
                // a name, a country, document types) rather than by the listed participants themselves.
                try {
                    for (var search : WorkerDirectorySearches.decodeResults(output.bytes(), 1)) {
                        var matches = search.matches();
                        text.append("  directory ").append(search.environment()).append(' ')
                            .append(search.status()).append(" retry=").append(search.retryAfterSeconds())
                            .append(" first=").append(search.firstIndex())
                            .append(" found=").append(search.totalCount() > 0)
                            .append(" page=").append(matches.size())
                            .append(" ids=").append(matches.stream().filter(m -> !m.participantId().isBlank()).count())
                            .append(" named=").append(matches.stream().filter(m -> !m.entities().isEmpty()
                                && !m.displayName().isBlank()).count())
                            .append(" typed=").append(matches.stream().filter(m -> m.documentTypeCount() > 0).count())
                            .append(' ').append(search.message()).append('\n');
                    }
                } catch (IOException exception) {
                    text.append("  undecodable directory results: ").append(exception).append('\n');
                }
            }
            appendIssues(text, output.validationReport(), "  ", registered);
        }
        String stable = JOB_DIRECTORY.matcher(text).replaceAll("job-*");
        return result.status() + " issues=" + result.validationReport().issues().size()
            + " outputs=" + result.outputs().size() + " " + sha(stable.getBytes(StandardCharsets.UTF_8))
            + "\n" + stable + REGISTERED_SECTION + String.join("\n", registered);
    }

    /**
     * Null when the native fingerprint matches the JVM one, otherwise what differs. The compared parts
     * must be equal. Each registered-version list of the native worker must name the same newest
     * version as the JVM list and contain only versions of the JVM list, in the same order.
     */
    static String difference(String jvm, String other) {
        if (other == null) {
            return "the native worker gave no result";
        }
        int jvmSection = jvm.indexOf(REGISTERED_SECTION);
        int otherSection = other.indexOf(REGISTERED_SECTION);
        if (jvmSection < 0 || otherSection < 0) {
            return "a fingerprint has no registered-versions section";
        }
        if (!jvm.substring(0, jvmSection).equals(other.substring(0, otherSection))) {
            return "the results differ";
        }
        List<String> jvmLists = jvm.substring(jvmSection + REGISTERED_SECTION.length()).lines().toList();
        List<String> otherLists = other.substring(otherSection + REGISTERED_SECTION.length()).lines().toList();
        if (jvmLists.size() != otherLists.size()) {
            return "the reports state " + jvmLists.size() + " and " + otherLists.size() + " version lists";
        }
        for (int index = 0; index < jvmLists.size(); index++) {
            List<String> jvmVersions = List.of(jvmLists.get(index).strip().split(REGISTERED_SEPARATOR));
            List<String> otherVersions = List.of(otherLists.get(index).strip().split(REGISTERED_SEPARATOR));
            List<String> unknown = otherVersions.stream().filter(version -> !jvmVersions.contains(version)).toList();
            if (!unknown.isEmpty()) {
                return "the native worker registers versions the JVM worker does not: " + unknown;
            }
            if (!jvmVersions.getFirst().equals(otherVersions.getFirst())) {
                return "the newest registered version differs: " + jvmVersions.getFirst()
                    + " and " + otherVersions.getFirst();
            }
            if (!jvmVersions.stream().filter(otherVersions::contains).toList().equals(otherVersions)) {
                return "the native worker lists its registered versions in another order";
            }
        }
        return null;
    }

    private static void appendIssues(StringBuilder text, ValidationReport report, String indent,
                                     List<String> registered) {
        for (ValidationIssue issue : report.issues()) {
            String line = String.valueOf(issue);
            int lead = RuleSetVersions.CODE.equals(issue.code()) ? line.indexOf(REGISTERED_LEAD) : -1;
            int end = lead < 0 ? -1 : line.indexOf(", location=", lead);
            if (end > lead) {
                String list = line.substring(lead + REGISTERED_LEAD.length(), end).strip();
                registered.add(indent + (list.endsWith(".") ? list.substring(0, list.length() - 1) : list));
                line = line.substring(0, lead) + "Registered versions: see below." + line.substring(end);
            }
            text.append(indent).append(line).append(" details=").append(report.detailsFor(issue))
                .append(" guidance=").append(report.guidanceFor(issue)).append('\n');
        }
    }

    private static String outputDigest(WorkerOutput output) {
        if (output.kind().equals("peppol-results") || output.kind().equals("peppol-directory-results")) {
            return "decoded below";
        }
        if (!output.kind().equals("pdf")) {
            return sha(output.bytes());
        }
        try (PDDocument document = Loader.loadPDF(output.bytes())) {
            String extracted = new PDFTextStripper().getText(document);
            return "pdf pages=" + document.getNumberOfPages()
                + " text=" + sha(extracted.getBytes(StandardCharsets.UTF_8)) + " attached=" + attachedFiles(document);
        } catch (IOException exception) {
            return "unreadable pdf " + exception.getClass().getSimpleName();
        }
    }

    private static Map<String, String> attachedFiles(PDDocument document) throws IOException {
        Map<String, String> files = new java.util.TreeMap<>();
        var names = document.getDocumentCatalog().getNames();
        var embedded = names == null ? null : names.getEmbeddedFiles();
        var entries = embedded == null ? null : embedded.getNames();
        if (entries != null) {
            for (var entry : entries.entrySet()) {
                var content = entry.getValue().getEmbeddedFile();
                files.put(entry.getKey(), content == null ? "empty" : sha(content.toByteArray()));
            }
        }
        return files;
    }

    private static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes), 0, 8);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Run every scenario on one client and return fingerprints keyed by scenario name. */
    static Map<String, String> run(List<Scenario> list, InvoiceWorkerClient client,
                                   Consumer<String> progress) {
        Map<String, String> results = new LinkedHashMap<>();
        for (Scenario scenario : list) {
            WorkerResult result = scenario.sourcePdf() == null && scenario.inputPath() == null
                ? client.execute(scenario.request())
                : client.execute(scenario.request(), scenario.inputPath(), scenario.sourcePdf());
            results.put(scenario.name(), fingerprint(result));
            progress.accept(scenario.name() + " -> " + result.status()
                + (result.errorCode().isEmpty() ? "" : " " + result.errorCode()));
        }
        return results;
    }
}

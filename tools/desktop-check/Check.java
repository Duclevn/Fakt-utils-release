import com.facturxutils.core.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

class Check {
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    static void clean(ValidationReport report, String label) {
        check(!report.hasBlockingErrors() && report.warningCount() == 0,
            label + " " + report.summary());
    }

    public static void main(String[] args) throws Exception {
        var version = Runtime.version();
        check(version.feature() == 25 && version.compareTo(Runtime.Version.parse("25.0.5.1")) >= 0
            , "Java 25 on " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        var service = new FacturxService();
        var country = TestInvoice.Country.AUSTRIA;
        var format = TestInvoice.Format.PEPPOL_BIS;
        var invoice = new TestInvoice(country, format, TestInvoice.processes(country, format, false).getFirst(),
            false, "DEMO-001", LocalDate.now(), "", null, country.sampleLines(), List.of());
        var dir = Path.of("").toAbsolutePath();
        var file = dir.resolve("Hóa đơn.xml");
        byte[] xml = service.createTestInvoice(invoice);
        check(service.isUblSyntax(xml), "Create UBL");
        clean(service.validateXml(xml, file.toUri().toString()), "Validate UBL");
        service.saveXml(file, xml, SaveOptions.STRICT, ValidationProfile.DEFAULT);
        service.openXmlWithAnalysis(file);
        check(Arrays.equals(Files.readAllBytes(file), xml), "Save and reopen a Unicode path");
        byte[] cii = service.convertUblToCiiContent(file, xml).xml();
        check(service.isCiiSyntax(cii), "Convert UBL to CII");
        var ciiFile = Files.write(dir.resolve("CII.xml"), cii);
        byte[] back = service.convertCiiToUblContent(ciiFile, cii).xml();
        check(service.isUblSyntax(back) && new String(back, UTF_8).contains("DEMO-001"), "Convert CII to UBL");
        byte[] preview = service.visualizeXmlIntoPdf(xml);
        check(new String(preview, 0, 5, UTF_8).equals("%PDF-"), "Render XML as PDF");
        var pdf = Files.write(dir.resolve("Factur-X.pdf"), service.convertToFacturx(cii, dir));
        byte[] attached = service.extractPrimaryXml(pdf);
        check(service.isCiiSyntax(attached) && new String(attached, UTF_8).contains("DEMO-001"),
            "Extract embedded CII from Factur-X");
        clean(service.validatePdf(pdf), "Validate Factur-X");
        try {
            service.overwriteXml(file, "<Invoice>".getBytes(UTF_8));
            throw new AssertionError("Malformed XML accepted");
        } catch (FacturxException expected) {
            check(Arrays.equals(Files.readAllBytes(file), xml), "Preserve original on failed save");
        }
        // Only the screenshot fixture has masked IDs. Validation above uses the original.
        String sample = new String(xml, UTF_8).replaceAll("ATU[0-9]{8}", "ATXXXXXXXXX")
            .replace("schemeID=\"9914\">ATXXXXXXXXX", "schemeID=\"9914\">XXXXXXXXXXX");
        check(!sample.contains("ATU") && sample.contains("XXXXXXXXXXX"), "Mask IDs for screenshot");
        Files.writeString(dir.resolve("Example.xml"), sample);
        if (Boolean.getBoolean("test.interactions")) {
            Files.write(dir.resolve("Example.pdf"), service.convertToFacturx(sample.getBytes(UTF_8), dir));
            String invalid = sample.replaceFirst("(?<=<cbc:PayableAmount currencyID=\"EUR\">)[^<]+", "0.01");
            check(!sample.equals(invalid), "Introduce wrong amount");
            Files.writeString(dir.resolve("Invalid.xml"), invalid);
        }
    }
}

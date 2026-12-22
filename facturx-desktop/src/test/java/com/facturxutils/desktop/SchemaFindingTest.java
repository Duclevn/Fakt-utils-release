package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.FacturxService;
import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchemaFindingTest {
    /** An XSD error has a line to go to, and the window says that the business rules did not run. */
    @Test
    void anXsdErrorHasItsLineAndSaysThatTheRulesDidNotRun() {
        FacturxService service = new FacturxService();
        TestInvoice.Country country = TestInvoice.Country.BELGIUM;
        TestInvoice.Format format = TestInvoice.Format.PEPPOL_BIS;
        String number = "<cbc:ID>XSD-1</cbc:ID>";
        String xml = new String(service.createTestInvoice(new TestInvoice(country, format,
            TestInvoice.processes(country, format, false).getFirst(), false, "XSD-1", LocalDate.of(2026, 12, 8),
            "", null, country.sampleLines(), List.of())), StandardCharsets.UTF_8)
            .replace(number, number + "\n<cbc:Unknown>x</cbc:Unknown>");

        ValidationReport report = service.validateXml(
            xml.getBytes(StandardCharsets.UTF_8), "invoice.xml", ValidationProfile.DEFAULT);

        List<ValidationIssue> shown = ValidationUiPresentation.actionableIssues(report.issues());
        assertEquals(1, shown.size(), report.issues().toString());
        assertEquals(ValidationLocations.lineAt(xml, xml.indexOf("<cbc:Unknown>")),
            new ValidationLocations(xml).line(shown.getFirst()));
        assertTrue(FindingCard.rulesNotRunNote(report, shown.getFirst())
            .startsWith(Messages.text("rules.not.run.business")));
        String summary = ValidationUiPresentation.runSummary(ValidationProfile.DEFAULT, report);
        assertTrue(summary.contains(Messages.text("label.value", Messages.text("invoice.profile.rules"), Messages.text("result.failed.skipped", Messages.text("count.errors", 1)))), summary);
    }

    @Test
    void aSetWhoseRulesDidNotRunIsNotCalledPassed() {
        assertEquals(Messages.text("rules.skipped"), new ValidationUiPresentation.SetOutcome(
            ValidationUiPresentation.ValidationSet.FRANCE_CTC, 0, 0, true).statusLabel());
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationReport;
import java.util.List;
import org.junit.jupiter.api.Test;

class FindingTargetTest {
    private static ValidationIssue issue(ValidationReport report, String location, String test) {
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-CL-25", "Scheme not valid", location, "EN16931 UBL",
            new ValidationIssueDetails("", test, "fatal"), "");
        return report.issues().getLast();
    }

    @Test
    void anAttributeLocationKeepsTheTermOfItsElement() {
        ValidationReport report = new ValidationReport();
        ValidationIssue issue = issue(report,
            "/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID/@schemeID", "false");

        FindingTarget target = FindingTarget.of(issue, report);

        assertEquals("BT-34 Seller electronic address", target.termLabel());
        assertEquals("schemeID", target.attribute());
        assertEquals(List.of("cac:Party", "cbc:EndpointID"), target.crumbs());
        assertEquals("cac:Party › cbc:EndpointID › @schemeID", target.breadcrumb());
    }

    @Test
    void anElementLocationTakesTheAttributeTheValidatorsTestLooksAt() {
        ValidationReport report = new ValidationReport();
        ValidationIssue issue = issue(report,
            "/Invoice[1]/cac:AccountingSupplierParty[1]/cac:Party[1]/cac:PartyIdentification[1]/cbc:ID[1]",
            "contains($codes, @schemeID)");

        FindingTarget target = FindingTarget.of(issue, report);

        assertEquals("BT-29 Seller identifier", target.termLabel());
        assertEquals("schemeID", target.attribute());
        assertEquals("cac:PartyIdentification › cbc:ID › @schemeID", target.breadcrumb());
    }

    @Test
    void severalAttributesInTheTestMeanNoSingleAttribute() {
        ValidationReport report = new ValidationReport();
        ValidationIssue issue = issue(report,
            "/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID", "@schemeID and @name");

        assertEquals("", FindingTarget.of(issue, report).attribute());
    }

    @Test
    void aLocationThatIsNotAnXPathIsAboutNoElement() {
        ValidationReport report = new ValidationReport();
        ValidationIssue issue = issue(report, "invoice.pdf", "false");

        FindingTarget target = FindingTarget.of(issue, report);

        assertEquals(FindingTarget.NONE, target);
        assertEquals("", target.termLabel());
        assertTrue(target.breadcrumb().isEmpty());
    }
}

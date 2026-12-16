package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.Severity;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ValidationLocationsTest {
    private static final String XML = String.join("\n",
        "<?xml version=\"1.0\"?>",
        "<rsm:CrossIndustryInvoice xmlns:rsm=\"urn:rsm\" xmlns:ram=\"urn:ram\">",
        "  <rsm:ExchangedDocument>",
        "    <ram:ID>INV-1</ram:ID>",
        "  </rsm:ExchangedDocument>",
        "</rsm:CrossIndustryInvoice>");

    private static ValidationIssue issue(String location) {
        return new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "BR-1", "message", location);
    }

    @Test
    void lineAtCountsFromOne() {
        assertEquals(1, ValidationLocations.lineAt("abc", 0));
        assertEquals(2, ValidationLocations.lineAt("a\nb", 2));
        assertEquals(2, ValidationLocations.lineAt("a\nb", 99));
    }

    @Test
    void anElementIsFoundOnItsLineOfTheValidatedText() {
        ValidationLocations locations = new ValidationLocations(XML);
        assertEquals(4, locations.line(issue(
            "/rsm:CrossIndustryInvoice/rsm:ExchangedDocument/ram:ID")));
    }

    @Test
    void aFindingThatCannotBeLocatedHasNoLine() {
        ValidationLocations locations = new ValidationLocations(XML);
        assertEquals(0, locations.line(null));
        assertEquals(0, locations.line(issue("document level")));
        assertEquals(0, locations.line(issue("/rsm:CrossIndustryInvoice/ram:Missing")));
    }

    @Test
    void thousandsOfFindingsOnALargeFileAreLocatedInAFewPasses() {
        int count = 20_000;
        StringBuilder xml = new StringBuilder("<Invoice xmlns=\"urn:x\" xmlns:cac=\"urn:cac\" xmlns:cbc=\"urn:cbc\">\n");
        for (int line = 1; line <= count; line++) {
            xml.append("  <cac:InvoiceLine>\n    <cbc:ID>").append(line).append("</cbc:ID>\n")
                .append("    <cbc:Note>").append("x".repeat(300)).append("</cbc:Note>\n  </cac:InvoiceLine>\n");
        }
        xml.append("</Invoice>\n");
        List<ValidationIssue> issues = new ArrayList<>();
        for (int line = 1; line <= count; line++) {
            issues.add(issue("/:Invoice[1]/cac:InvoiceLine[" + line + "]/cbc:ID[1]"));
        }
        ValidationLocations locations = new ValidationLocations(xml.toString());

        // One scan of the text per finding took minutes here; the index takes well under a second.
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            for (int line = 1; line <= count; line++) {
                assertEquals(3 + (line - 1) * 4, locations.line(issues.get(line - 1)));
            }
        });
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.desktop.FindingCard.TechnicalRow;
import com.facturxutils.desktop.ValidationUiPresentation.ValidationSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FindingCardTest {
    private static ValidationReport report(ValidationIssueDetails details, String guidance) {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-06",
            "An Invoice shall contain the Seller name (BT-27).", "/Invoice/cac:AccountingSupplierParty/cac:Party",
            "EN16931 UBL", details, guidance);
        return report;
    }

    private static ValidationIssue first(ValidationReport report) {
        return report.issues().getFirst();
    }

    private static FindingCard.View view(ValidationReport report, boolean outdated) {
        ValidationIssue issue = first(report);
        return new FindingCard.View(issue, report, ValidationUiPresentation.validationSet(issue),
            Optional.empty(), "BT-27 Seller name", 2, 5, outdated);
    }

    @Test
    void theTechnicalGridLeavesOutTheTestWhenItIsJustFalse() {
        ValidationReport report = report(new ValidationIssueDetails("invoice.xml", "false", "fatal"), "");

        List<String> labels = FindingCard.technicalRows(report, first(report)).stream()
            .map(TechnicalRow::label).toList();

        assertFalse(labels.contains("Validator test"), labels.toString());
        assertTrue(labels.containsAll(List.of("Layer / engine", "Rule artefact", "Context", "Source document",
            "Validator flag / role")), labels.toString());
    }

    @Test
    void theTechnicalGridShowsARealValidatorTestAndMapsFatalToError() {
        ValidationReport report = report(
            new ValidationIssueDetails("invoice.xml", "string-length(normalize-space(cbc:Name)) > 0", "fatal"), "");

        List<TechnicalRow> rows = FindingCard.technicalRows(report, first(report));

        TechnicalRow test = rows.stream().filter(row -> row.label().equals("Validator test")).findFirst().orElseThrow();
        assertEquals("string-length(normalize-space(cbc:Name)) > 0", test.value());
        assertTrue(test.mono());
        TechnicalRow role = rows.stream().filter(row -> row.label().startsWith("Validator flag")).findFirst()
            .orElseThrow();
        assertFalse(role.value().toLowerCase().contains("fatal"), role.value());
    }

    @Test
    void aRowWithNothingToSayIsLeftOut() {
        ValidationReport report = report(ValidationIssueDetails.EMPTY, "");

        List<String> labels = FindingCard.technicalRows(report, first(report)).stream()
            .map(TechnicalRow::label).toList();

        assertFalse(labels.contains("Source document"));
        assertFalse(labels.contains("Validator flag / role"));
        assertFalse(labels.contains("Validator test"));
    }

    @Test
    void theCollapsedFooterSummarisesArtefactEngineAndFlag() {
        ValidationReport report = report(new ValidationIssueDetails("", "x", "fatal"), "");

        String summary = FindingCard.technicalSummary(report, first(report));

        assertTrue(summary.startsWith("EN16931 UBL · "), summary);
        assertTrue(summary.contains("Invoice rules (phive)"), summary);
        assertTrue(summary.endsWith("Error"), summary);
        assertFalse(summary.contains("PHIVE"), summary);
    }

    @Test
    void theLayerAndTheFlagAreReadableWhileTheCoreValuesStayAsTheyAre() {
        assertEquals("Invoice rules (phive)", FindingCard.engineLabel(ValidationLayer.PHIVE));
        assertEquals("France CTC (phive)", FindingCard.engineLabel(ValidationLayer.FR_CTC));
        assertEquals("Error", FindingCard.roleText("ERROR"));
        assertEquals("Error", FindingCard.roleText("fatal"));
        assertEquals("Warning", FindingCard.roleText("WARNING"));
        assertEquals("", FindingCard.roleText(""));
        // The text a finding is copied with keeps the engine's own label.
        assertEquals("PHIVE", ValidationLayer.PHIVE.displayLabel());
    }

    @Test
    void guidanceIsEmptyWhenTheValidatorGaveNone() {
        ValidationReport without = report(ValidationIssueDetails.EMPTY, "");
        ValidationReport with = report(ValidationIssueDetails.EMPTY, " One of: 380, 381, 384 ");

        assertEquals("", FindingCard.guidance(without, first(without)));
        assertEquals("One of: 380, 381, 384", FindingCard.guidance(with, first(with)));
    }

    @Test
    void theSubtitleNamesSeverityAndSetAndNotesAnOutOfDateRun() {
        ValidationReport report = report(ValidationIssueDetails.EMPTY, "");
        ValidationIssue issue = first(report);
        ValidationSet set = ValidationUiPresentation.validationSet(issue);

        assertEquals("Error · " + set.label(), FindingCard.subtitle(issue, set, false));
        assertTrue(FindingCard.subtitle(issue, set, true).endsWith("out of date, the element may have moved"));
    }

    @Test
    void aFindingWithoutAnXmlPlaceSaysWhy() {
        ValidationIssue pdf = new ValidationIssue(Severity.ERROR, ValidationLayer.KALTBLUT, "PDFA-1",
            "Font not embedded", "invoice.pdf");
        ValidationIssue noLocation = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "BR-X", "m", "");
        ValidationIssue absent = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "BR-Y", "m",
            "/Invoice/cbc:Nothing");

        assertTrue(FindingCard.noPlaceNote(pdf).startsWith("No place in the XML:"));
        assertTrue(FindingCard.noPlaceNote(pdf).contains("PDF"), FindingCard.noPlaceNote(pdf));
        assertTrue(FindingCard.noPlaceNote(noLocation).contains("no element"), FindingCard.noPlaceNote(noLocation));
        assertTrue(FindingCard.noPlaceNote(absent).contains("not found"), FindingCard.noPlaceNote(absent));
    }

    @Test
    void aGenericLabelIsNeverPresentedAsWhatTheValidatorReported() {
        // The XSD/SAX error of a Factur-X sample: the validator gives the source file, the card shows the
        // app's own label "Validation rule" for it.
        ValidationIssue sax = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "invalid",
            "[SAX] cvc-complex-type.2.4.a: Invalid content", "fx.pdf");
        ValidationIssue named = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "BR-Z", "m",
            "Invoice header");

        assertEquals("Validation rule", sax.displayLocation());
        assertEquals("No place in the XML: the validator reported no element for this finding.",
            FindingCard.noPlaceNote(sax));
        assertTrue(FindingCard.noPlaceNote(named).contains("“Invoice header”"), FindingCard.noPlaceNote(named));
    }

    @Test
    void theBreadcrumbIsTheShortPathOfTheLocation() {
        ValidationReport report = report(ValidationIssueDetails.EMPTY, "");

        assertEquals(List.of("cac:AccountingSupplierParty", "cac:Party"), FindingCard.breadcrumb(view(report, false)));
    }

    @Test
    void theBreadcrumbEndsWithTheFaultyAttributeAndUsesOneSeparator() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-CL-25", "Endpoint identifier scheme not valid",
            "/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID", "EN16931 UBL",
            new ValidationIssueDetails("", "@schemeID = $code-list", "fatal"), "");
        ValidationIssue issue = first(report);

        FindingTarget target = FindingTarget.of(issue, report);

        assertEquals("BT-34 Seller electronic address", target.termLabel());
        assertEquals("schemeID", target.attribute());
        assertEquals("cac:Party › cbc:EndpointID › @schemeID", target.breadcrumb());
        FindingCard.View view = new FindingCard.View(issue, report, ValidationUiPresentation.validationSet(issue),
            Optional.empty(), target.termLabel(), 1, 1, false);
        assertEquals(List.of("cac:Party", "cbc:EndpointID", "@schemeID"), FindingCard.breadcrumb(view));
    }

    @Test
    void theAccessibleTextKeepsSeverityCodeSetPositionAndMessage() {
        ValidationReport report = report(ValidationIssueDetails.EMPTY, "");

        String text = FindingCard.accessibleText(view(report, false));

        assertTrue(text.startsWith("Error BR-06"), text);
        assertTrue(text.contains("finding 2 of 5"), text);
        assertTrue(text.contains("Seller name"), text);
    }
}

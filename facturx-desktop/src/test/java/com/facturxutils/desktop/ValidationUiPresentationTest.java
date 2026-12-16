package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationProfile;
import java.util.List;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationReport;
import org.junit.jupiter.api.Test;

class ValidationUiPresentationTest {
    @Test
    void aggregatesErrorAndFatalFindingsIntoDesktopErrorCount() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "ERROR", "Error finding");
        report.add(Severity.FATAL, ValidationLayer.XML, "FATAL", "Fatal finding");
        report.add(Severity.WARNING, ValidationLayer.DDD, "WARNING", "Warning finding");

        assertEquals(1, report.errorCount());
        assertEquals(1, report.fatalCount());
        assertEquals(2, ValidationUiPresentation.blockingCount(report));
        assertEquals(1, ValidationUiPresentation.warningCount(report));
        assertEquals("2 errors, 1 warning", ValidationUiPresentation.summary(report));
    }

    @Test
    void preservesWarningAndValidPresentation() {
        ValidationReport warningReport = new ValidationReport();
        warningReport.add(Severity.WARNING, ValidationLayer.DDD, "WARNING", "Warning finding");
        assertEquals(0, ValidationUiPresentation.blockingCount(warningReport));
        assertEquals("0 errors, 1 warning", ValidationUiPresentation.summary(warningReport));

        ValidationReport validReport = new ValidationReport();
        validReport.add(Severity.INFO, ValidationLayer.INPUT, "INFO", "Informational finding");
        assertEquals(0, ValidationUiPresentation.blockingCount(validReport));
        assertEquals("0 errors, 0 warnings", ValidationUiPresentation.summary(validReport));
    }

    @Test
    void dropsOnlyARuleIdPrefixThatRepeatsTheRuleColumn() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-47",
            "[BR-47]-Each VAT breakdown (BG-23) shall be defined through a VAT category code (BT-118).");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-CL-10", "[BR-CL-10] Any identifier must be coded.");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-48", "[BR-47]-A different rule's prefix stays.");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-49", "[BR-49]-");
        List<ValidationIssue> issues = report.issues();

        assertEquals("Each VAT breakdown (BG-23) shall be defined through a VAT category code (BT-118).",
            ValidationUiPresentation.displayMessage(issues.get(0)));
        assertEquals("Any identifier must be coded.", ValidationUiPresentation.displayMessage(issues.get(1)));
        assertEquals("[BR-47]-A different rule's prefix stays.", ValidationUiPresentation.displayMessage(issues.get(2)));
        assertEquals("[BR-49]-", ValidationUiPresentation.displayMessage(issues.get(3)));
        // Copied findings keep the validator's own text.
        assertTrue(ValidationUiPresentation.formatIssue(report, issues.get(0)).contains("[BR-47]-Each VAT"));
    }

    @Test
    void cleansAMessageIntoOneLineWithoutItsRepeatedRulePrefix() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-FR-13_BT-34",
            "BR-FR-13/BT-34 : Le BT-34 est obligatoire.\n\t\t\tValeur actuelle : BT-34=\"\".");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-47", "[BR-47]-Each VAT breakdown\n   shall be defined.");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-50", "Note: a different prefix stays.");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-51", "BR-51 :");
        List<ValidationIssue> issues = report.issues();

        assertEquals("Le BT-34 est obligatoire. Valeur actuelle : BT-34=\"\".",
            ValidationUiPresentation.cleanMessage(issues.get(0)));
        assertEquals("Each VAT breakdown shall be defined.", ValidationUiPresentation.cleanMessage(issues.get(1)));
        assertEquals("Note: a different prefix stays.", ValidationUiPresentation.cleanMessage(issues.get(2)));
        // A message that is only the prefix is kept rather than emptied.
        assertEquals("BR-51 :", ValidationUiPresentation.cleanMessage(issues.get(3)));
    }

    @Test
    void shortensAnXPathToItsLastTwoSteps() {
        assertEquals("SellerTradeParty / URIUniversalCommunication", ValidationUiPresentation.shortPath(
            "/rsm:CrossIndustryInvoice[1]/rsm:SupplyChainTradeTransaction[1]/ram:SellerTradeParty[1]"
                + "/ram:URIUniversalCommunication[1]"));
        assertEquals("CrossIndustryInvoice", ValidationUiPresentation.shortPath("/rsm:CrossIndustryInvoice[1]"));
        assertEquals("Invoice / ID", ValidationUiPresentation.shortPath("/Invoice[1]/cbc:ID[@schemeID='a/b'][1]"));
        assertEquals("PDF container", ValidationUiPresentation.shortPath("PDF container"));
        assertEquals("", ValidationUiPresentation.shortPath(null));
    }

    @Test
    void mapsBothBlockingSeveritiesToErrorLabel() {
        assertEquals("Error", ValidationUiPresentation.severityLabel(Severity.ERROR));
        assertEquals("Error", ValidationUiPresentation.severityLabel(Severity.FATAL));
        assertEquals("Warning", ValidationUiPresentation.severityLabel(Severity.WARNING));
        assertEquals("Info", ValidationUiPresentation.severityLabel(Severity.INFO));
    }

    @Test
    void normalizesTechnicalFatalRoleWithoutChangingCoreMetadata() {
        ValidationReport report = new ValidationReport();
        report.add(
            Severity.FATAL,
            ValidationLayer.PHIVE,
            "FATAL",
            "Fatal finding",
            "invoice.xml",
            "rule.sch",
            new ValidationIssueDetails("invoice.xml", "true()", "FATAL_ERROR"));
        String rawRole = report.detailsFor(report.issues().getFirst()).role();

        assertEquals("FATAL_ERROR", rawRole);
        assertEquals("ERROR", ValidationUiPresentation.roleLabel(rawRole));
        assertEquals("ERROR", ValidationUiPresentation.roleLabel("fatal"));
        assertEquals("ERROR in rule", ValidationUiPresentation.roleLabel("FATAL_ERROR in rule"));
    }

    @Test
    void formatsAllValidationDetailsForScrollableSaveDialogs() {
        ValidationReport report = new ValidationReport();
        report.add(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "VERAPDF-6.2.11-1",
            "Output intent is missing.",
            "/root/document[0]/Catalog[0]",
            "Kaltblut veraPDF PDF/A",
            new ValidationIssueDetails(
                "facturex.pdf",
                "exists(/Catalog/OutputIntents)",
                "ERROR"));
        report.add(
            Severity.ERROR,
            ValidationLayer.PHIVE,
            "BR-CL-14",
            "The scheme identifier is not valid for this endpoint.",
            "/rsm:CrossIndustryInvoice/ram:URIID",
            "EN 16931",
            new ValidationIssueDetails("edited.xml", "matches($schemeID)", "FATAL_ERROR"));

        String details = ValidationUiPresentation.formatValidationDetails(report);

        assertTrue(details.contains("VERAPDF-6.2.11-1"), details);
        assertTrue(details.contains("Output intent is missing."), details);
        assertTrue(details.contains("/root/document[0]/Catalog[0]"), details);
        assertTrue(details.contains("exists(/Catalog/OutputIntents)"), details);
        assertTrue(details.contains("BR-CL-14"), details);
        assertTrue(details.contains("/rsm:CrossIndustryInvoice/ram:URIID"), details);
        assertTrue(details.contains("matches($schemeID)"), details);
    }


    private static ValidationReport mixedFranceCtcReport() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.WARNING, ValidationLayer.FR_CTC, "BR-FR-W", "France warning");
        report.add(Severity.WARNING, ValidationLayer.PHIVE, "BR-W", "Profile warning");
        report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-FR-NEW", "Current error");
        report.add(Severity.INFO, ValidationLayer.PHIVE, "INFO", "Informational");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-CO-15", "Profile error");
        return report;
    }

    @Test
    void sortsBlockingFindingsBeforeWarningsRegardlessOfValidationSet() {
        List<ValidationIssue> sorted = ValidationUiPresentation.actionableIssues(
            mixedFranceCtcReport().issues());

        assertEquals(
            List.of("BR-CO-15", "BR-FR-NEW", "BR-W", "BR-FR-W"),
            sorted.stream().map(ValidationIssue::code).toList());
        assertTrue(sorted.getFirst().blocking(), "the first row, which is auto-selected, is blocking");
    }

    @Test
    void filtersByValidationSet() {
        List<ValidationIssue> issues = ValidationUiPresentation.actionableIssues(
            mixedFranceCtcReport().issues());

        assertEquals(issues, ValidationUiPresentation.filter(issues, null));
        assertEquals(
            List.of("BR-CO-15", "BR-W"),
            ValidationUiPresentation.filter(
                issues, ValidationUiPresentation.ValidationSet.INVOICE_RULES).stream()
                .map(ValidationIssue::code).toList());
        assertTrue(ValidationUiPresentation.filter(
            issues,
            ValidationUiPresentation.ValidationSet.PDF_CONTAINER).isEmpty());
    }

    @Test
    void summarisesPassAndFailPerValidationSet() {
        String line = ValidationUiPresentation.runSummary(
            ValidationProfile.FRANCE_CTC, mixedFranceCtcReport());

        assertTrue(line.startsWith("Rule set: France CTC. Ran "), line);
        assertTrue(line.contains("Invoice profile rules: failed (1 error, 1 warning)"), line);
        assertTrue(line.contains("FR CTC: failed (1 error, 1 warning)"), line);
        assertFalse(line.contains("1.3.1"), line);
    }

    @Test
    void showsTheDefaultRuleSetAsAutoAndKeepsTheCoreLabel() {
        assertEquals("Auto", ValidationUiPresentation.displayLabel(ValidationProfile.DEFAULT));
        assertEquals("Auto", ValidationUiPresentation.displayLabel(null));
        assertEquals(ValidationProfile.FRANCE_CTC.label(),
            ValidationUiPresentation.displayLabel(ValidationProfile.FRANCE_CTC));
        assertEquals("Default", ValidationProfile.DEFAULT.label());
    }

    @Test
    void doesNotInventSetsThatReportedNothing() {
        assertEquals(
            "Rule set: Auto. No validation set reported findings",
            ValidationUiPresentation.runSummary(ValidationProfile.DEFAULT, new ValidationReport()));
    }

    @Test
    void listsErrorAndWarningCountsPerSetForConfirmationDialogs() {
        String counts = ValidationUiPresentation.perSetCounts(mixedFranceCtcReport());

        assertTrue(counts.contains("Invoice profile rules: 1 error, 1 warning"), counts);
        assertTrue(counts.contains("FR CTC: 1 error"), counts);
        assertFalse(counts.contains("Info"), counts);
    }

    @Test
    void formatsASingleFindingWithItsValidationSet() {
        ValidationReport report = mixedFranceCtcReport();
        ValidationIssue issue = report.issues().get(2);

        String text = ValidationUiPresentation.formatIssue(report, issue);

        assertTrue(text.startsWith("[Error]"), text);
        assertTrue(text.contains("Validation set: FR CTC"), text);
        assertTrue(text.contains("Current error"), text);
        assertFalse(text.contains("Profile error"), text);
    }

    @Test
    void groupsFindingsBySetWithAnErrorSetFirstThenTheUsualOrder() {
        List<ValidationUiPresentation.Group> groups = ValidationUiPresentation.groupBySet(
            ValidationUiPresentation.actionableIssues(mixedFranceCtcReport().issues()));

        assertEquals(
            List.of(
                ValidationUiPresentation.ValidationSet.INVOICE_RULES,
                ValidationUiPresentation.ValidationSet.FRANCE_CTC),
            groups.stream().map(ValidationUiPresentation.Group::set).toList());
        assertEquals(List.of("BR-CO-15", "BR-W"),
            groups.getFirst().issues().stream().map(ValidationIssue::code).toList());
        assertEquals("1 error, 1 warning", groups.getFirst().counts());
        assertEquals("1 error, 1 warning", groups.getLast().counts());
    }

    @Test
    void aWarningOnlySetComesAfterASetWithAnErrorEvenWhenItsOrdinalIsLower() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.WARNING, ValidationLayer.XML, "W-XML", "xml warning");
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "E-RULE", "rule error");

        List<ValidationUiPresentation.Group> groups = ValidationUiPresentation.groupBySet(
            ValidationUiPresentation.actionableIssues(report.issues()));

        assertEquals(ValidationUiPresentation.ValidationSet.INVOICE_RULES, groups.getFirst().set());
        assertEquals(ValidationUiPresentation.ValidationSet.INPUT_XML, groups.getLast().set());
    }

    @Test
    void severalSetsAreReportedOnlyWhenTheFindingsComeFromMoreThanOne() {
        ValidationReport one = new ValidationReport();
        one.add(Severity.ERROR, ValidationLayer.PHIVE, "A", "a");
        one.add(Severity.WARNING, ValidationLayer.PHIVE, "B", "b");

        assertFalse(ValidationUiPresentation.severalSets(one.issues()));
        assertTrue(ValidationUiPresentation.severalSets(mixedFranceCtcReport().issues()));
    }

    @Test
    void aRowReadsSeverityRuleMessageElementAndLine() {
        ValidationIssue issue = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE, "BR-06",
            "An Invoice shall contain the Seller name.", "/Invoice/cac:Party");

        String text = ValidationUiPresentation.rowAccessibleText(issue, "BT-27 Seller name", true, 55);

        assertEquals("Error, BR-06. An Invoice shall contain the Seller name."
            + ". Element: BT-27 Seller name (missing). Line 55", text);
        assertEquals("Error, BR-06. An Invoice shall contain the Seller name.",
            ValidationUiPresentation.rowAccessibleText(issue, "", false, 0));
    }

    @Test
    void verdictTakesFocusOnlyWhenTheUserHasNotMovedOn() {
        assertTrue(ValidationUiPresentation.shouldFocusVerdict(true, true, true));
        assertFalse(ValidationUiPresentation.shouldFocusVerdict(false, true, true));
        assertFalse(ValidationUiPresentation.shouldFocusVerdict(true, false, true));
        assertFalse(ValidationUiPresentation.shouldFocusVerdict(true, true, false));
    }
}

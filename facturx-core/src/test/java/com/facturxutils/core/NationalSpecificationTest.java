package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Invoices whose own specification (BT-24) has no rule set in the app. */
class NationalSpecificationTest {
    private static final String EN16931 = "urn:cen.eu:en16931:2017";
    private static final String PORTUGAL = EN16931 + "#compliant#urn:feap.gov.pt:CIUS-PT:2.1.1";

    private final FacturxService service = new FacturxService();

    @ParameterizedTest
    @ValueSource(strings = {
        PORTUGAL,
        EN16931 + "#compliant#urn:example.org:cius:1.0"})
    void runsTheEn16931RulesAndSaysThatTheOwnRulesWereNotChecked(String specification, @TempDir Path folder) throws Exception {
        assertSameRules(ubl(EN16931), ubl(specification), specification);
        assertSameRules(cii(EN16931, folder), cii(specification, folder), specification);
    }

    /** The own specification changes nothing but the notice: the same EN 16931 findings, and no fatal one. */
    private void assertSameRules(byte[] plain, byte[] national, String specification) {
        ValidationReport expected = service.validateXml(plain, "invoice.xml");
        ValidationReport report = service.validateXml(national, "invoice.xml");
        assertEquals(findings(expected), findings(report));
        assertFalse(report.issues().stream().anyMatch(ValidationIssue::fatal), report.issues().toString());
        ValidationIssue notice = report.issues().stream()
            .filter(issue -> issue.code().equals(ValidationIssue.BASE_RULES_ONLY_CODE)).findFirst().orElseThrow();
        assertTrue(notice.warning());
        assertTrue(notice.message().endsWith(specification), notice.message());
        assertEquals(RuleSetVersions.of(expected), RuleSetVersions.of(report));
        assertTrue(RuleSetVersions.of(report).orElseThrow().ruleSet().startsWith("eu.cen.en16931:"));
    }

    private static List<String> findings(ValidationReport report) {
        return report.issues().stream()
            .filter(issue -> issue.blocking() || issue.warning())
            .filter(issue -> !issue.code().equals(ValidationIssue.BASE_RULES_ONLY_CODE))
            .map(issue -> issue.code() + " " + issue.location()).toList();
    }

    private byte[] cii(String specification, Path folder) throws Exception {
        Path source = Files.write(folder.resolve("invoice.xml"), ubl(specification));
        return Files.readAllBytes(service.convertUblToCii(source, ubl(specification)));
    }

    @Test
    void reportsABrokenEn16931Rule() throws Exception {
        String broken = new String(ubl(PORTUGAL), StandardCharsets.UTF_8)
            .replaceFirst("(<cbc:PayableAmount[^>]*>)[^<]*", "$199999.00");
        ValidationReport report = service.validateXml(broken.getBytes(StandardCharsets.UTF_8), "invoice.xml");
        assertTrue(report.issues().stream().anyMatch(issue -> issue.blocking() && issue.code().equals("BR-CO-16")),
            report.issues().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // An extension may allow what EN 16931 forbids, PINT is not based on it, and 2026 has no rules yet.
        EN16931 + "#conformant#urn:UBL.BE:1.0.0.20180214",
        EN16931 + "#compliant#urn:example.org:cius#conformant#urn:example.org:extension",
        "urn:peppol:pint:billing-1@eu-1",
        "urn:cen.eu:en16931:2026"})
    void neverJudgesOtherSpecificationsByTheEn16931Rules(String specification) throws Exception {
        ValidationReport report = service.validateXml(ubl(specification), "invoice.xml");
        assertTrue(report.issues().stream().anyMatch(ValidationIssue::fatal), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.code().equals(ValidationIssue.BASE_RULES_ONLY_CODE)), report.issues().toString());
    }

    @Test
    void aSpecificationWithItsOwnRulesHasNoNotice() throws Exception {
        for (String specification : new String[] {EN16931, EN16931 + "#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0"}) {
            assertEquals(0, service.validateXml(ubl(specification), "invoice.xml").issues().stream()
                .filter(issue -> issue.code().equals(ValidationIssue.BASE_RULES_ONLY_CODE)).count(), specification);
        }
    }

    private static byte[] ubl(String specification) throws Exception {
        try (var input = NationalSpecificationTest.class.getResourceAsStream("complete-ubl-invoice.xml")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8)
                .replaceFirst("(<cbc:CustomizationID>)[^<]*", "$1" + specification).getBytes(StandardCharsets.UTF_8);
        }
    }
}

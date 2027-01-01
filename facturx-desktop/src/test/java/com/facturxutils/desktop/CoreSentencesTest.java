package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CoreSentencesTest {
    private static final String PROCESS = "urn:fdc:peppol.eu:2017:poacc:billing:01:1.0";

    @Test
    void theCoresReasonsAreSaidInTheUiLanguageSentenceBySentence() {
        assertEquals(Messages.text("compatibility.unavailable"),
            CoreSentences.text("Invoice document type or SMP lookup result is unavailable."));
        assertEquals(Messages.text("compatibility.business.process", "S1") + " "
                + Messages.text("compatibility.unresolved") + " "
                + Messages.text("compatibility.active.processes", PROCESS + ", " + PROCESS),
            CoreSentences.text("The invoice's business process (BT-23) S1 is not a Peppol transport process. "
                + "The transport process is unresolved; select an allowed process. "
                + "Active allowed AS4 v2 processes: " + PROCESS + ", " + PROCESS + "."));
        assertEquals(Messages.text("compatibility.deprecated") + " " + Messages.text("compatibility.not.allowed", "none"),
            CoreSentences.text("The matched document type is deprecated but remains usable for existing "
                + "documents. The supplied process is not an allowed process for the matched document type; "
                + "choose one of the allowed processes. Active allowed AS4 v2 processes: none."));
        assertEquals("Something new.", CoreSentences.text("Something new."));
    }

    @Test
    void theCoresNoticesKeepTheirValues() {
        assertEquals(Messages.text("notice.no.rule.set", "eu.cen.en16931:ubl:1.3.15"),
            CoreSentences.text("No phive rule set is registered for VESID eu.cen.en16931:ubl:1.3.15."));
        assertEquals(Messages.text("notice.no.version", "9.9", "fr.ctc:ubl-invoice", "1.4-04, 1.3.1"),
            CoreSentences.text("Version 9.9 of rule set fr.ctc:ubl-invoice is not registered. "
                + "Registered versions, newest first: 1.4-04, 1.3.1."));
        assertEquals(Messages.text("notice.pdf.not.validated", "Line 1.\nLine 2"),
            CoreSentences.text("Could not validate PDF with Kaltblut: Line 1.\nLine 2"));
        assertEquals(Messages.text("lookup.result.unverified"),
            CoreSentences.text("Registered, but some Billing metadata could not be verified."));
    }

    /** The English bundle repeats the core's sentences, so a changed sentence shows here and in the bundle test. */
    @Test
    void theEnglishBundleHasTheCoresSentences() throws java.io.IOException {
        String core;
        try (var sources = java.nio.file.Files.walk(java.nio.file.Path.of("../facturx-core/src/main/java"))) {
            StringBuilder all = new StringBuilder();
            for (var source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                all.append(java.nio.file.Files.readString(source));
            }
            core = all.toString().replaceAll("\"\\s*\\+\\s*\"", "");
        }
        var english = Messages.bundle(java.util.Locale.ENGLISH);
        for (String key : english.keySet()) {
            if (key.startsWith("lookup.result.") || key.startsWith("notice.")) {
                String start = english.getString(key).split("\\{")[0];
                org.junit.jupiter.api.Assertions.assertTrue(core.contains('"' + start), key);
                if (key.matches("notice\\.(at|it|pl)\\..*")) {
                    for (String part : english.getString(key).split("\\{\\d}")) {
                        org.junit.jupiter.api.Assertions.assertTrue(core.contains(part), key + ": " + part);
                    }
                }
            }
        }
    }
}

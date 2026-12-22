package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CompatibilityReasonsTest {
    private static final String PROCESS = "urn:fdc:peppol.eu:2017:poacc:billing:01:1.0";

    @Test
    void theCoresReasonsAreSaidInTheUiLanguageSentenceBySentence() {
        assertEquals(Messages.text("compatibility.unavailable"),
            CompatibilityReasons.text("Invoice document type or SMP lookup result is unavailable."));
        assertEquals(Messages.text("compatibility.business.process", "S1") + " "
                + Messages.text("compatibility.unresolved") + " "
                + Messages.text("compatibility.active.processes", PROCESS + ", " + PROCESS),
            CompatibilityReasons.text("The invoice's business process (BT-23) S1 is not a Peppol transport process. "
                + "The transport process is unresolved; select an allowed process. "
                + "Active allowed AS4 v2 processes: " + PROCESS + ", " + PROCESS + "."));
        assertEquals(Messages.text("compatibility.deprecated") + " " + Messages.text("compatibility.not.allowed", "none"),
            CompatibilityReasons.text("The matched document type is deprecated but remains usable for existing "
                + "documents. The supplied process is not an allowed process for the matched document type; "
                + "choose one of the allowed processes. Active allowed AS4 v2 processes: none."));
        assertEquals("Something new.", CompatibilityReasons.text("Something new."));
    }
}

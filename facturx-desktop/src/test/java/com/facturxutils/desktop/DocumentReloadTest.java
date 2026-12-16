package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DocumentReloadTest {
    @Test
    void savingTheInvoiceKeepsEditedGeneratedXmlTabsOpen() {
        // The main save reloaded the invoice through the open path and removed every generated tab
        // without running their discard confirmation, losing unsaved edits.
        assertTrue(DocumentReload.AFTER_SAVE.keepsGeneratedTabs());
    }

    @Test
    void openingAnotherInvoiceStillClosesGeneratedTabs() {
        assertFalse(DocumentReload.OPEN.keepsGeneratedTabs());
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Save as never replaces a file open in the window (TD-05); a refresh failure is not a failed save (TD-30). */
class SaveTargetGuardTest {

    @Test
    void recognizesTheOpenInvoiceWhateverTheSpelling() {
        Path open = Path.of("invoices", "invoice.xml").toAbsolutePath();
        List<Path> openFiles = List.of(open, Path.of("out", "converted-cii.xml"));

        assertTrue(FacturxDesktopApp.isOneOf(Path.of("invoices", ".", "invoice.xml"), openFiles));
        assertTrue(FacturxDesktopApp.isOneOf(Path.of("out", "x", "..", "converted-cii.xml"), openFiles));
        assertFalse(FacturxDesktopApp.isOneOf(Path.of("invoices", "invoice-copy.xml"), openFiles));
        assertFalse(FacturxDesktopApp.isOneOf(open, List.of()));
    }

    @Test
    void recognizesAnotherNameForAnOpenFile(@org.junit.jupiter.api.io.TempDir Path directory) throws IOException {
        Path source = Files.writeString(directory.resolve("source.xml"), "invoice");
        Path alias = directory.resolve("alias.xml");
        try {
            Files.createLink(alias, source);
        } catch (UnsupportedOperationException | IOException unavailable) {
            org.junit.jupiter.api.Assumptions.abort("Hard links unavailable: " + unavailable);
        }
        assertTrue(FacturxDesktopApp.isOneOf(alias, List.of(source)));
    }

    @Test
    void aFailureAfterTheWorkFinishedSaysTheWorkFinished() {
        DesktopDialogs.ErrorText text = FacturxDesktopApp.resultNotShown(
            new IllegalStateException("tab was closed", new IOException("cause")));

        assertEquals("The operation finished, but the window could not show its result.", text.summary());
        assertFalse(text.summary().toLowerCase(java.util.Locale.ROOT).contains("failed"));
        assertTrue(text.technical().contains("tab was closed"), text.technical());
        assertTrue(text.technical().contains("cause"), text.technical());
    }
}

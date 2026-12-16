package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandLineInvoiceTest {
    @TempDir
    Path temporaryDirectory;

    /** What the Windows ANSI code page makes of a path: every non-ASCII character becomes '?'. */
    private static String asCodePageArgument(Path path) {
        StringBuilder lossy = new StringBuilder();
        path.toString().codePoints().forEach(codePoint -> lossy.append(codePoint < 0x80 ? (char) codePoint : '?'));
        return lossy.toString();
    }

    @Test
    void findsAnInvoiceWhoseNameLostCharactersToTheCodePage() throws Exception {
        Path folder = Files.createDirectory(temporaryDirectory.resolve("Profil Đức ế 日本"));
        Path invoice = Files.writeString(folder.resolve("facture-đơn-請求.xml"), "<invoice/>");

        String argument = asCodePageArgument(invoice);
        assertTrue(argument.contains("?"));

        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), CommandLineInvoice.resolve(argument));
        CommandLineInvoice.Result result = CommandLineInvoice.find(List.of("--flag", argument));
        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), result.invoice());
        assertEquals(Optional.empty(), result.notFound());
    }

    @Test
    void findsAnInvoiceWhoseNameTheCodePageReplacedByLookAlikes() throws Exception {
        // What Windows-1252 makes of "probe-Đức-日本\\hóa-đơn.xml": best-fit look-alikes and '?'.
        Path folder = Files.createDirectory(temporaryDirectory.resolve("probe-Đức-日本"));
        Path invoice = Files.writeString(folder.resolve("hóa-đơn.xml"), "<invoice/>");
        String argument = temporaryDirectory + java.io.File.separator + "probe-Ð?c-??" + java.io.File.separator + "hóa-don.xml";

        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), CommandLineInvoice.resolve(argument));
    }

    @Test
    void findsANameThatBestFitTurnedIntoPlainAscii() throws Exception {
        Path invoice = Files.writeString(temporaryDirectory.resolve("đơn.xml"), "<invoice/>");
        String argument = temporaryDirectory + java.io.File.separator + "don.xml";

        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), CommandLineInvoice.resolve(argument));
    }

    @Test
    void findsAPlainPathAsItIs() throws Exception {
        Path invoice = Files.writeString(temporaryDirectory.resolve("invoice.pdf"), "%PDF");
        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), CommandLineInvoice.resolve(invoice.toString()));
    }

    @Test
    void neverGuessesBetweenSeveralMatches() throws Exception {
        Files.writeString(temporaryDirectory.resolve("facture-é.xml"), "<a/>");
        Files.writeString(temporaryDirectory.resolve("facture-è.xml"), "<b/>");
        String argument = asCodePageArgument(temporaryDirectory) + java.io.File.separator + "facture-?.xml";
        assertEquals(Optional.empty(), CommandLineInvoice.resolve(argument));
    }

    @Test
    void aLostCharacterIsNeverAnAsciiOne() {
        String emoji = "a" + Character.toString(0x1F600) + "b";
        assertTrue(CommandLineInvoice.matchesLostCharacters("??c", "Đức"));
        assertTrue(CommandLineInvoice.matchesLostCharacters("FACTURE-?", "facture-ê"));
        assertTrue(CommandLineInvoice.matchesLostCharacters("a?b", emoji));
        assertTrue(CommandLineInvoice.matchesLostCharacters("a??b", emoji));
        assertFalse(CommandLineInvoice.matchesLostCharacters("a?.xml", "ab.xml"));
        assertFalse(CommandLineInvoice.matchesLostCharacters("a?.xml", "a.xml"));
        assertFalse(CommandLineInvoice.matchesLostCharacters("a?.xml", "aéé.xml"));
        assertTrue(CommandLineInvoice.matchesLostCharacters("Ð?c", "Đức"));
        assertFalse(CommandLineInvoice.matchesLostCharacters("dox", "đơn"));
        assertFalse(CommandLineInvoice.matchesLostCharacters("don.pdf", "đơn.xml"));
    }

    @Test
    void reportsAnInvoiceArgumentThatNamesNoFileAndIgnoresOtherArguments() {
        String missing = temporaryDirectory.resolve("missing.xml").toString();
        CommandLineInvoice.Result result = CommandLineInvoice.find(List.of("--verbose", "notes.txt", missing));
        assertEquals(Optional.empty(), result.invoice());
        assertEquals(Optional.of(missing), result.notFound());

        CommandLineInvoice.Result none = CommandLineInvoice.find(List.of("--verbose", "notes.txt"));
        assertEquals(Optional.empty(), none.invoice());
        assertEquals(Optional.empty(), none.notFound());
    }
}

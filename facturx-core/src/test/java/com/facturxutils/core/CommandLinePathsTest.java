package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandLinePathsTest {
    @TempDir
    Path temporaryDirectory;

    private static String codePoints(int... codePoints) {
        return new String(codePoints, 0, codePoints.length);
    }

    /** What the Windows ANSI code page makes of a path when it lacks every non-ASCII character. */
    private static String lossy(Path path) {
        StringBuilder argument = new StringBuilder();
        path.toString().codePoints().forEach(c -> argument.append(c < 0x80 ? (char) c : '?'));
        return argument.toString();
    }

    @Test
    void findsThePathWhoseCharactersTheCodePageLost() throws Exception {
        Path folder = Files.createDirectory(temporaryDirectory.resolve(codePoints('V', 'i', 0x1EC7, 't', '-', 0x141, 0xF3, 'd', 0x17A)));
        Path invoice = Files.writeString(folder.resolve(codePoints('h', 0xF3, 'a', '-', 0x111, 0x1A1, 'n', '.', 'x', 'm', 'l')), "<a/>");

        assertTrue(lossy(invoice).contains("?"));
        assertEquals(List.of(invoice.toAbsolutePath().normalize()), CommandLinePaths.candidates(lossy(invoice)));
        assertEquals(List.of(folder.toAbsolutePath().normalize()), CommandLinePaths.candidates(lossy(folder)));
        assertEquals(Optional.of(invoice.toAbsolutePath().normalize()), CommandLinePaths.findFile(lossy(invoice)));
    }

    @Test
    void anExistingPlainNameIsAmbiguousWhenANonAsciiNameCanAlsoBecomeIt() throws Exception {
        Path plain = Files.writeString(temporaryDirectory.resolve("don.xml"), "<a/>");
        Path accented = Files.writeString(temporaryDirectory.resolve(codePoints(0x111, 0x1A1, 'n', '.', 'x', 'm', 'l')), "<b/>");

        List<Path> found = CommandLinePaths.candidates(plain.toString());

        assertEquals(2, found.size(), found.toString());
        assertTrue(found.contains(plain.toAbsolutePath().normalize()));
        assertTrue(found.contains(accented.toAbsolutePath().normalize()));
    }

    @Test
    void aPlainPathIsItsOwnOnlyCandidate() throws Exception {
        Path invoice = Files.writeString(temporaryDirectory.resolve("invoice.xml"), "<a/>");
        Files.writeString(temporaryDirectory.resolve("invoice2.xml"), "<b/>");
        String viaParent = temporaryDirectory + File.separator + "sub" + File.separator + ".." + File.separator + "invoice.xml";
        Files.createDirectory(temporaryDirectory.resolve("sub"));

        assertEquals(List.of(invoice.toAbsolutePath().normalize()), CommandLinePaths.candidates(invoice.toString()));
        assertEquals(List.of(invoice.toAbsolutePath().normalize()), CommandLinePaths.candidates(viaParent));
        assertEquals(List.of(), CommandLinePaths.candidates(temporaryDirectory.resolve("missing.xml").toString()));
        assertEquals(List.of(), CommandLinePaths.candidates(" "));
    }

    @Test
    void severalLostCharacterMatchesAreAllReported() throws Exception {
        Files.writeString(temporaryDirectory.resolve(codePoints('f', '-', 0xE9, '.', 'x', 'm', 'l')), "<a/>");
        Files.writeString(temporaryDirectory.resolve(codePoints('f', '-', 0xE8, '.', 'x', 'm', 'l')), "<b/>");
        String argument = temporaryDirectory + File.separator + "f-?.xml";

        assertEquals(2, CommandLinePaths.candidates(argument).size());
        assertEquals(Optional.empty(), CommandLinePaths.findFile(argument));
    }

    @Test
    void aLongNameOfNonAsciiCharactersIsMatchedQuickly() {
        // The recursive matcher tried the same positions again for every matching non-ASCII
        // character: 40 of them took longer than anyone would wait.
        String name = "\u0416".repeat(40) + " (1).pdf";
        // A code page that has the letter keeps it: each one both matches itself and may stand for any letter.
        String argument = "\u0416".repeat(40) + " (2).pdf";
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> {
            assertEquals(false, CommandLinePaths.matchesLostCharacters(argument, name));
            assertTrue(CommandLinePaths.matchesLostCharacters("\u0416".repeat(40) + " (1).pdf", name));
            assertTrue(CommandLinePaths.matchesLostCharacters("?".repeat(40) + " (1).pdf", name));
        });
    }

    @Test
    void anOutputNameIsTheExistingFileOnlyWhenItNamesItExactly() {
        Path accented = Path.of("data", "r\u00e9f.xml");
        // ref.xml is a valid new name: it must not replace r\u00e9f.xml, which it only resembles.
        assertTrue(CommandLinePaths.matchesLostCharacters("ref.xml", "r\u00e9f.xml"));
        assertEquals(false, CommandLinePaths.namesExactly("data/ref.xml", accented));
        assertTrue(CommandLinePaths.namesExactly("data/./ref.xml", Path.of("data", "ref.xml")));
        assertEquals(false, CommandLinePaths.namesExactly("ref-dir/sub/existing.xml",
            Path.of("r\u00e9f-dir", "sub", "existing.xml")));
        assertEquals(false, CommandLinePaths.namesExactly("data/r?f.xml", accented));
    }
}

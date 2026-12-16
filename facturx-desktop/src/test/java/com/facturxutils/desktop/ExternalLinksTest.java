package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExternalLinksTest {
    private static final URI PAGE = URI.create("https://apps.microsoft.com/detail/9n5h0wng3qsj");

    @Test
    void windowsHandsThePageToTheShellWithoutAwt() {
        List<String> command = ExternalLinks.command("Windows 11", "C:\\Windows", PAGE);

        assertTrue(command.getFirst().toLowerCase().endsWith("rundll32.exe"), command.toString());
        assertEquals(List.of("url.dll,FileProtocolHandler", PAGE.toASCIIString()), command.subList(1, 3));
    }

    @Test
    void macOsAndLinuxUseTheirOwnOpener() {
        assertEquals(List.of("/usr/bin/open", PAGE.toString()), ExternalLinks.command("Mac OS X", null, PAGE));
        assertEquals(List.of("xdg-open", PAGE.toString()), ExternalLinks.command("Linux", null, PAGE));
    }

    @Test
    void onlyAnHttpsPageIsOpened() {
        assertThrows(IllegalArgumentException.class, () -> ExternalLinks.open("file:///C:/Windows/notepad.exe"));
        assertThrows(IllegalArgumentException.class, () -> ExternalLinks.open("ms-settings:"));
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Properties;

import org.junit.jupiter.api.Test;

class SmoothTextTest {
    private static final String KEY = "prism.subpixeltext";

    @Test
    void windowsTextIsSmoothedInBothDirections() {
        Properties properties = new Properties();
        properties.setProperty("os.name", "Windows 11");
        FacturxDesktopApp.smoothText(properties);
        assertEquals("vertical", properties.getProperty(KEY));
    }

    @Test
    void aChosenSettingAndOtherSystemsAreLeftAlone() {
        Properties chosen = new Properties();
        chosen.setProperty("os.name", "Windows 11");
        chosen.setProperty(KEY, "on");
        FacturxDesktopApp.smoothText(chosen);
        assertEquals("on", chosen.getProperty(KEY));

        Properties mac = new Properties();
        mac.setProperty("os.name", "Mac OS X");
        FacturxDesktopApp.smoothText(mac);
        assertNull(mac.getProperty(KEY));
    }
}

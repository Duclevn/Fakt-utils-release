package com.facturxutils.desktop;

import java.util.prefs.Preferences;

enum DesktopTheme {
    LIGHT(Messages.text("light"), DesktopUi.SUN_ICON),
    DARK(Messages.text("dark"), DesktopUi.MOON_ICON),
    DIMMED(Messages.text("dimmed"), DesktopUi.DIMMED_ICON),
    CHRISTMAS(Messages.text("christmas"), DesktopUi.SNOWFLAKE_ICON);

    final String label;
    final String icon;

    DesktopTheme(String label, String icon) {
        this.label = label;
        this.icon = icon;
    }

    static DesktopTheme read(Preferences preferences) {
        if (preferences.getBoolean("dimmed-theme", false)) {
            return DIMMED;
        }
        if (preferences.getBoolean("dark-theme", false)) {
            return DARK;
        }
        return preferences.getBoolean("christmas-theme", false) ? CHRISTMAS : LIGHT;
    }

    void save(Preferences preferences) {
        preferences.putBoolean("dark-theme", this == DARK);
        preferences.putBoolean("christmas-theme", this == CHRISTMAS);
        if (this == DIMMED) {
            preferences.putBoolean("dimmed-theme", true);
        } else {
            preferences.remove("dimmed-theme");
        }
    }
}

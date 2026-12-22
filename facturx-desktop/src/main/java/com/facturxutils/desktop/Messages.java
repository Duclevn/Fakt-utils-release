package com.facturxutils.desktop;

import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.prefs.Preferences;
import javafx.scene.input.KeyCombination;

final class Messages {
    static final String PROPERTY = "peppolutils.language";
    static final String BASE = "com.facturxutils.desktop.messages";
    static final List<String> LANGUAGES = List.of("en", "fr", "de", "es", "nl");
    static final String LANGUAGE = selectedLanguage();
    private static final Locale LOCALE = Locale.forLanguageTag(LANGUAGE);
    private static final ResourceBundle BUNDLE = bundle(LOCALE);

    static ResourceBundle bundle(Locale locale) {
        return ResourceBundle.getBundle(BASE, locale,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    private Messages() {
    }

    static Preferences preferences() {
        return Preferences.userNodeForPackage(FacturxDesktopApp.class);
    }

    private static String selectedLanguage() {
        String override = System.getProperty(PROPERTY);
        if (override == null) {
            // The native executable treats all command-line arguments as application arguments.
            override = System.getenv("PEPPOLUTILS_UI_FLOW_LANGUAGE");
        }
        return select(override == null ? preferences().get("language", "en") : override);
    }

    static String select(String code) {
        String normalized = code.toLowerCase(Locale.ROOT);
        return LANGUAGES.contains(normalized) ? normalized : "en";
    }

    static String name(String code) {
        return switch (code) {
            case "fr" -> "Français";
            case "de" -> "Deutsch";
            case "es" -> "Español";
            case "nl" -> "Nederlands";
            default -> "English";
        };
    }

    static void initialize() {
        Locale.setDefault(LOCALE);
    }

    static String text(String key, Object... args) {
        if (!BUNDLE.containsKey(key)) {
            System.getLogger(Messages.class.getName()).log(System.Logger.Level.WARNING, "Missing message {0}", key);
            return key;
        }
        String pattern = BUNDLE.getString(key);
        if (pattern.contains("@")) {
            pattern = shortcut(pattern);
        }
        if (args.length == 0) {
            return pattern;
        }
        // Page and line numbers, identifiers and amounts retain their original representation.
        if (!pattern.contains(",choice,") && !pattern.contains(",number")) {
            args = java.util.Arrays.stream(args).map(String::valueOf).toArray();
        }
        return new MessageFormat(pattern, LOCALE).format(args);
    }

    static String error(Throwable failure) {
        if (!LANGUAGE.equals("en") && failure instanceof com.facturxutils.core.FacturxException core) {
            String key = "core." + core.getCode().name();
            if (BUNDLE.containsKey(key)) {
                return text(key);
            }
        }
        return failure.getMessage();
    }

    static String detailedError(Throwable failure) {
        String summary = error(failure);
        String detail = failure.getMessage();
        return detail == null || detail.isBlank() || detail.equals(summary)
            ? summary : text("error.detail", summary, detail);
    }

    static String environment(com.facturxutils.core.PeppolEnvironment environment) {
        return text(environment.name().toLowerCase(Locale.ROOT));
    }

    // Use the same map key in MenuItem and Scene so JavaFX dispatches a shortcut only once.
    static KeyCombination accelerator(KeyCombination keys) {
        return shortcut(keys).equals(keys.getDisplayText()) ? keys : new LocalAccelerator(keys);
    }

    private static final class LocalAccelerator extends KeyCombination {
        private final KeyCombination keys;

        LocalAccelerator(KeyCombination keys) {
            super(keys.getShift(), keys.getControl(), keys.getAlt(), keys.getMeta(), keys.getShortcut());
            this.keys = keys;
        }

        @Override
        public boolean match(javafx.scene.input.KeyEvent event) {
            return keys.match(event);
        }

        @Override
        public String getName() {
            return keys.getName();
        }

        @Override
        public String getDisplayText() {
            return shortcut(keys);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof LocalAccelerator accelerator && keys.equals(accelerator.keys);
        }

        @Override
        public int hashCode() {
            return keys.hashCode();
        }
    }

    static String shortcut(KeyCombination keys) {
        return shortcut(keys.getDisplayText().replace("Ctrl+", "@shortcut@").replace("Shift+", "@shift@")
            .replace("Enter", "@enter@").replace("Esc", "@esc@"));
    }

    static String shortcut(String pattern) {
        return shortcut(pattern, System.getProperty("os.name", "").startsWith("Mac"));
    }

    static String shortcut(String pattern, boolean mac) {
        if (mac) {
            pattern = pattern.replace("@shortcut@@shift@", "@shift@@shortcut@");
        }
        String shift = switch (LANGUAGE) {
            case "de" -> "Umschalt+";
            case "fr" -> "Maj+";
            case "es" -> "Mayús+";
            default -> "Shift+";
        };
        String enter = switch (LANGUAGE) {
            case "de" -> "Eingabe";
            case "fr" -> "Entrée";
            case "es" -> "Intro";
            default -> "Enter";
        };
        return pattern.replace("@shortcut@", mac ? "⌘" : "de".equals(LANGUAGE) ? "Strg+" : "Ctrl+")
            .replace("@shift@", mac ? "⇧" : shift).replace("@enter@", mac ? "↩" : enter)
            .replace("@esc@", "fr".equals(LANGUAGE) ? "Échap" : "Esc");
    }
}

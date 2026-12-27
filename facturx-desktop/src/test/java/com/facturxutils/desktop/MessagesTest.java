package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class MessagesTest {
    private static final Pattern ARGUMENT = Pattern.compile("\\{(\\d+)(?:,([a-z]+))?");
    private static final Pattern UI_LITERAL = Pattern.compile(
        "(?:new\\s+(?:Label|Button|Menu|MenuItem|RadioMenuItem|CheckMenuItem|RadioButton|CheckBox|Tooltip|Text|Hyperlink|ToggleButton)"
        + "|set(?:Text|Title|PromptText|AccessibleText|AccessibleHelp|HeaderText|ContentText)|status|announce|showError)"
        + "\\s*\\(\\s*\"([^\"\\n]*[a-zA-Z][^\"\\n]*)\"");

    @Test
    void trimNoticeKeepsCountsAndLocalizesGuidance() {
        var issue = new com.facturxutils.core.ValidationIssue(com.facturxutils.core.Severity.WARNING,
            com.facturxutils.core.ValidationLayer.PHIVE, "WORKER-REPORT-TRIMMED",
            "Shown: 12 of 22. Omitted: 1 fatal, 2 errors, 3 warnings, 4 other.", "");
        assertEquals(Messages.text("report.trimmed", 12, 22, 1, 2, 3, 4), ValidationUiPresentation.displayMessage(issue));
        assertEquals(Messages.text("report.trimmed.help"), ValidationUiPresentation.guidance(null, issue));
    }

    @Test
    void theBaseRulesNoticeNamesTheSpecification() {
        var issue = new com.facturxutils.core.ValidationIssue(com.facturxutils.core.Severity.WARNING,
            com.facturxutils.core.ValidationLayer.PHIVE, com.facturxutils.core.ValidationIssue.BASE_RULES_ONLY_CODE,
            "Only the EN 16931 rules were checked. Fakt-utils has no rule set for urn:cen.eu:en16931:2017#compliant#urn:x", "");
        assertEquals(Messages.text("base.rules.only", "urn:cen.eu:en16931:2017#compliant#urn:x"),
            ValidationUiPresentation.displayMessage(issue));
    }

    @Test
    void unlistedSchemeRemainsVisible() {
        var endpoint = new com.facturxutils.core.PeppolEndpointCandidate(com.facturxutils.core.PeppolParty.BUYER,
            "123", "ANONYMIZED", "", com.facturxutils.core.PeppolEndpointState.INVALID_SCHEME, null, "raw");
        var reason = InvoiceOverview.lookupTarget(endpoint).reason();
        assertTrue(reason.contains("ANONYMIZED") && reason.contains("Peppol"));
    }

    @Test
    void englishNeverFallsBackToTheHostLanguage() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.FRANCE);
            assertEquals("Cancel", Messages.bundle(Locale.ENGLISH).getString("cancel"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void restartReopensJustTheInvoiceWithTheCurrentRuntime() {
        Path invoice = Path.of("facture été 1.xml").toAbsolutePath();
        Path application = Path.of("Program Files", "fakt-utils.jar");
        var options = java.util.List.of("-Xmx512m", "-Dpeppolutils.native.cacheRoot=cache",
            "-Dpeppolutils.language=en", "-Djava.library.path=old", "-javaagent:agent.jar");
        assertEquals(java.util.List.of("java", options.get(0), options.get(1), "-jar", application.toString()),
            FacturxDesktopLauncher.restartCommand("java", application, null, options));
        assertEquals(java.util.List.of("java", "-jar", application.toString(), invoice.toString()),
            FacturxDesktopLauncher.restartCommand("java", application, invoice));
        assertEquals(java.util.List.of("Fakt-utils.exe", invoice.toString()),
            FacturxDesktopLauncher.restartCommand("Fakt-utils.exe", null, invoice));
        assertEquals(java.util.List.of("Fakt-utils.exe"),
            FacturxDesktopLauncher.restartCommand("Fakt-utils.exe", null, null));
    }

    @Test
    void unsupportedLanguagesDefaultToEnglish() {
        assertEquals("en", Messages.select("pt"));
        assertEquals("de", Messages.select("DE"));
        assertEquals("Français", Messages.name("fr"));
        assertEquals("Español", Messages.name("es"));
    }

    @Test
    void coreErrorsKeepTheirEnglishDiagnosticAcrossWorkerTransport() throws IOException {
        Properties base = bundle("");
        for (var code : com.facturxutils.core.FacturxException.Code.values()) {
            if (code != com.facturxutils.core.FacturxException.Code.UNSPECIFIED) {
                assertTrue(base.containsKey("core." + code.name()), code.name());
            }
        }
        var result = com.facturxutils.desktop.worker.WorkerResult.failed("id", "CORE_MALFORMED_XML", "XML error.");
        var failure = assertThrows(com.facturxutils.core.FacturxException.class,
            () -> com.facturxutils.desktop.worker.WorkerResultAdapter.validationReport(result));
        assertEquals("XML error.", failure.getMessage());
        assertEquals(Messages.LANGUAGE.equals("en") ? "XML error." : Messages.text("core.MALFORMED_XML"),
            Messages.error(failure));
        assertTrue(Messages.detailedError(failure).contains("XML error."));
    }

    @Test
    void bundlesHaveIdenticalKeysAndArguments() throws IOException {
        Properties base = bundle("");
        for (String code : Messages.LANGUAGES) {
            Properties translated = code.equals("en") ? base : bundle("_" + code);
            assertEquals(base.stringPropertyNames(), translated.stringPropertyNames(), code);
            for (String key : base.stringPropertyNames()) {
                String text = translated.getProperty(key);
                assertFalse(text.isBlank(), code + " " + key);
                assertEquals(arguments(base.getProperty(key)), arguments(text), code + " " + key);
                if (text.contains("{")) {
                    new MessageFormat(text, Locale.forLanguageTag(code));
                }
            }
        }
    }

    private static Set<String> arguments(String text) {
        return ARGUMENT.matcher(text).results().map(m -> m.group()).collect(Collectors.toSet());
    }

    private static Properties bundle(String suffix) throws IOException {
        Properties result = new Properties() {
            @Override
            public synchronized Object put(Object key, Object value) {
                assertFalse(containsKey(key), "Duplicate key " + key + " in " + suffix);
                return super.put(key, value);
            }
        };
        try (var stream = Messages.class.getResourceAsStream("messages" + suffix + ".properties");
             var reader = new java.io.InputStreamReader(stream, StandardCharsets.UTF_8)) {
            result.load(reader);
        }
        return result;
    }

    @Test
    void directUiLabelsBelongInBundles() throws IOException {
        Set<String> keys = bundle("").stringPropertyNames();
        Set<String> allowed = Set.of("Xg", "Ag", "docs.peppol.eu", "YYYY-MM-DD", "OpenPeppol eDEC Code Lists v", "Fakt-utils", "XML");
        try (var sources = Files.walk(Path.of("src/main/java/com/facturxutils/desktop"))) {
            for (Path source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
                String code = Files.readString(source);
                var references = Pattern.compile("(?:Messages\\.text|ErrorTitle\\.of)\\(\"([^\"]+)\"[,)]").matcher(code);
                while (references.find()) {
                    assertTrue(keys.contains(references.group(1)), source + " " + references.group(1));
                }
                assertFalse(hardCodedReport(code), source.toString());
                if (!source.getParent().endsWith("worker")) {
                    for (String line : code.lines().map(String::strip).toList()) {
                        assertFalse(hardCoded(line), source + " " + line);
                        if (!Set.of("Messages.java", "DesktopDialogs.java").contains(source.getFileName().toString())) {
                            assertFalse(line.contains(".getMessage()"), source + " " + line);
                        }
                    }
                }
                var matches = UI_LITERAL.matcher(code);
                while (matches.find()) {
                    assertTrue(allowed.contains(matches.group(1)), source + " " + matches.group());
                }
            }
        }
    }

    private static final Pattern ENGLISH_FRAGMENT = Pattern.compile(
        "(?:\"(?:[a-zA-Z]+ )+[a-zA-Z ]*\"\\s*\\+|\\+\\s*\" [a-zA-Z][a-zA-Z )]*\""
        + "|static\\s+final\\s+String\\s+\\w+\\s*=\\s*\"[A-Za-z]+ [A-Za-z]"
        + "|String\\.format\\((?:Locale\\.ROOT, )?\"[A-Za-z]+ |\\+\\s*\"[A-Za-z]{2,}\""
        + "|throw new IllegalArgumentException\\(\"[A-Za-z]+(?: [A-Za-z]+)*\""
        + "|replaceFirst\\(\" [a-zA-Z]+ |\\.contains\\(\"(?:open|save|repair|visualize|validation|link)\"\\)"
        + "|Messages\\.text\\(\"[^\"]+\"\\)\\s*\\+\\s*(?:Messages\\.|[a-zA-Z])"
        + "|\\+\\s*\": \"\\s*\\+"
        + "|new\\s+\\w*(?:Row|Entry|Item|Command|Heading)\\(\"[a-zA-Z][a-zA-Z ]*\""
        + "|(?:return|case \\w+ ->)\\s+\"[A-Z][a-z]+ [a-z][a-z ]+[\u0021.?]?\""
        + "|(?:getText\\(\\)|(?<!command\\.)title\\(\\)|charAt\\(0\\))\\.toLowerCase\\()");
    private static final Set<String> TECHNICAL = Set.of(" XML", "Java ", "XRechnung ", "schemeID ", "VESID");

    private static boolean hardCodedReport(String code) {
        return Pattern.compile("report\\.add\\([^;]*?\"[A-Za-z]+ [a-zA-Z]").matcher(code).find();
    }

    private static boolean hardCoded(String line) {
        if (line.startsWith("//") || line.startsWith("*") || line.startsWith("throw new IOException(")
            || line.startsWith("throw new IllegalStateException(\"Missing resource ")) {
            return false;
        }
        var matches = ENGLISH_FRAGMENT.matcher(line);
        while (matches.find()) {
            if (TECHNICAL.stream().noneMatch(word -> matches.group().contains("\"" + word + "\""))) {
                return true;
            }
        }
        return false;
    }

    @Test
    void scannerCatchesIndirectLabelsAndGrammarInCode() {
        assertTrue(hardCodedReport("report.add(code,\n \"Report truncated\");"));
        for (String sample : java.util.List.of(
            "static final String HINT = \"Start here\";", "String.format(\"Open %s\", file)",
            "label + \"words\"", "throw new IllegalArgumentException(\"Invalid\")",
            "return \"converted \" + syntax;", "code + \" in \" + output.title", "size + \" bits)\"",
            "label.replaceFirst(\" on .*\", \" on —\")", "new TotalRow(\"Net price\", amount, false)",
            "Messages.text(\"lookup\") + Messages.text(\"buyer\")", "title.contains(\"open\")",
            "facet.label() + \": \" + value", "list.title().toLowerCase(Locale.ROOT)")) {
            assertTrue(hardCoded(sample), sample);
        }
    }

    @Test
    void shortcutsAndDurationUnitsFollowTheSelectedLanguage() {
        assertEquals("⇧⌘P ↩", Messages.shortcut("@shortcut@@shift@P @enter@", true));
        String[] names = switch (Messages.LANGUAGE) {
            case "de" -> new String[] {"Strg+", "Umschalt+", "Eingabe", "Esc", "Minute", "Stunde"};
            case "fr" -> new String[] {"Ctrl+", "Maj+", "Entrée", "Échap", "minute", "heure"};
            case "es" -> new String[] {"Ctrl+", "Mayús+", "Intro", "Esc", "minuto", "hora"};
            case "nl" -> new String[] {"Ctrl+", "Shift+", "Enter", "Esc", "minuut", "uur"};
            default -> new String[] {"Ctrl+", "Shift+", "Enter", "Esc", "minute", "hour"};
        };
        boolean mac = System.getProperty("os.name", "").startsWith("Mac");
        var shortcut = TopBar.SAVE_AS_SHORTCUT;
        assertEquals(Messages.accelerator(shortcut), Messages.accelerator(shortcut));
        assertEquals(Messages.shortcut(shortcut), Messages.accelerator(shortcut).getDisplayText());
        assertTrue(Messages.text("find.in.xml.ctrl.f").contains((mac ? "⌘" : names[0]) + "F"));
        assertTrue(Messages.text("previous.match.shift.enter").contains((mac ? "⇧↩" : names[1] + names[2])));
        assertTrue(Messages.text("close.esc").contains(names[3]));
        assertTrue(Messages.text("count.minutes", 1).endsWith("1 " + names[4]));
        assertTrue(Messages.text("count.hours", 1).endsWith("1 " + names[5]));
        assertEquals(Messages.text("check.that.the.file.is.a.readable"), DesktopDialogs.nextStepFor("open.failed"));
        assertEquals(Messages.text("open.the.address.from.your.browser.instead"), DesktopDialogs.nextStepFor("open.link.failed"));
    }

    @Test
    void reviewedTerminologyAndTypography() throws IOException {
        for (String code : Messages.LANGUAGES) {
            Properties values = bundle(code.equals("en") ? "" : "_" + code);
            assertEquals("Business Card", values.getProperty("business.card"), code);
            assertEquals("Business Card", values.getProperty("business.card.heading"), code);
            assertEquals("Card", values.getProperty("card"), code);
            assertNotEquals(values.getProperty("appearance"), values.getProperty("visualize.from.xml"));
            for (String key : values.stringPropertyNames()) {
                String value = values.getProperty(key);
                assertFalse(value.matches(".*(?:Ctrl|Strg|Shift|Umschalt|Maj|Mayús)\\+.*"), code + " " + key);
                if (code.equals("fr") && !key.equals("copy.every.library.as.group.artifact.version")) {
                    assertFalse(Pattern.compile("(?<!\\u00a0)[;?!»]|(?<![\\d\\u00a0]):|«(?!\\u00a0)").matcher(value).find(), key);
                }
            }
        }
        Properties dutch = bundle("_nl");
        assertEquals("{0} of {1}", dutch.getProperty("or.shortcuts"));
        assertEquals("Geen fouten of waarschuwingen.", dutch.getProperty("no.errors.or.warnings"));
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.desktop.PaletteSearch.Command;
import com.facturxutils.desktop.PaletteSearch.Row;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaletteSearchTest {
    private final List<String> ran = new ArrayList<>();
    private final PaletteSearch search = new PaletteSearch(
        List.of(
            command("Open invoice", "file", "Ctrl+O", null),
            command("Save changes", "file write", "Ctrl+S", "Open an invoice first"),
            command("Validate · Auto", "check rules", "F5", null),
            command("Validate · France CTC", "check rules", "", null),
            command("Convert UBL to CII", "", "", null),
            command("Convert CII to UBL", "", "", "The open XML is UBL; available when it is CII"),
            command("Theme: Dark", "appearance", "", null)),
        CodeListCatalog::load,
        (list, code) -> ran.add(list + "/" + code),
        text -> ran.add("peppol " + text));

    private Command command(String title, String keywords, String shortcut, String reason) {
        return new Command(title, title, keywords, () -> shortcut, () -> reason, () -> ran.add(title));
    }

    private List<String> titles(String text) {
        return search.find(text).rows().stream().map(Row::title).toList();
    }

    @Test
    void themeCommandsShareTheSelectedAppearance() {
        var theme = new javafx.beans.property.SimpleObjectProperty<>(DesktopTheme.LIGHT);
        List<Command> commands = new ArrayList<>();
        FacturxDesktopApp.addThemeCommands(commands, theme);
        assertEquals(List.of(Messages.text("theme.format", Messages.text("light")), Messages.text("theme.format", Messages.text("dark")), Messages.text("theme.format", Messages.text("dimmed")), Messages.text("theme.format", Messages.text("christmas"))),
            commands.stream().map(Command::title).toList());
        var themes = new PaletteSearch(commands, CodeListCatalog::load, (list, code) -> {}, text -> {});
        themes.find(Messages.text("dimmed")).rows().getFirst().run().run();
        assertEquals(DesktopTheme.DIMMED, theme.get());
        assertEquals(Messages.text("in.use"), themes.find(Messages.text("dimmed")).rows().getFirst().reason());
        assertEquals(commands.stream().map(Command::title).toList(),
            themes.find(Messages.text("theme.format", "").strip()).rows().stream().map(Row::title).toList());
        theme.set(DesktopTheme.CHRISTMAS);
        assertTrue(themes.find(Messages.text("dimmed")).rows().getFirst().available());
    }

    @Test
    void aFewLettersFindACommandByItsTitleOrKeywords() {
        assertEquals(List.of("Validate · Auto", "Validate · France CTC"), titles("val"));
        assertEquals(List.of("Validate · France CTC"), titles("VAL fr"));
        assertEquals(List.of("Theme: Dark"), titles("appear"));
        assertEquals(List.of("Theme: Dark"), titles("> dark"));
        assertEquals(List.of("Validate · Auto", "Validate · France CTC"), titles("vldt"));
        assertTrue(titles("zzz").isEmpty());
        assertTrue(search.find("zzz").message().equals(Messages.text("no.command.matches.start.with.for.a")));
    }

    @Test
    void anUnavailableCommandStaysWithItsReasonAfterTheOthers() {
        assertEquals(List.of("Convert UBL to CII", "Convert CII to UBL"), titles("ubl"));
        Row row = search.find("cii to").rows().getLast();
        assertFalse(row.available());
        assertEquals("Convert CII to UBL, " + Messages.text("unavailable.reason", "The open XML is UBL; available when it is CII"), row.spoken());
        assertEquals(7, titles("").size());
        assertFalse(search.find("").rows().getLast().available());
    }

    @Test
    void theCommandRunLastComesFirst() {
        search.find("theme").rows().getFirst().run().run();
        search.find("france").rows().getFirst().run().run();
        assertEquals(List.of("Theme: Dark", "Validate · France CTC"), ran);
        assertEquals(List.of("Validate · France CTC", "Theme: Dark", "Open invoice"), titles("").subList(0, 3));
        assertEquals("Validate · France CTC", titles("val").getFirst());
    }

    @Test
    void aHashSearchesTheBundledCodeLists() {
        Row row = search.find("#0009").rows().getFirst();
        assertTrue(row.title().startsWith("0009 · "), row.title());
        assertTrue(row.detail().startsWith(Messages.text("catalog.participant.identifier.schemes")), row.detail());
        row.run().run();
        assertEquals(List.of(CodeListCatalog.PARTICIPANT_SCHEMES + "/0009"), ran);
        assertTrue(titles("#siret").stream().anyMatch(title -> title.startsWith("0009")));
        assertEquals(PaletteSearch.CODE_LIMIT, titles("#urn").size());
        assertTrue(titles("#").isEmpty());
        assertTrue(titles("#zzqqx").isEmpty());
    }

    @Test
    void anAtSignSendsNothingUntilItsRowRuns() {
        assertTrue(titles("@").isEmpty());
        Row lookup = search.find("@0225:123456789").rows().getFirst();
        Row directory = search.find("@ Some company").rows().getFirst();
        assertEquals(Messages.text("lookup.in.peppol", "0225:123456789"), lookup.title());
        assertEquals(Messages.text("search.the.peppol.directory.for.format", "Some company"), directory.title());
        assertTrue(ran.isEmpty());
        lookup.run().run();
        directory.run().run();
        assertEquals(List.of("peppol 0225:123456789", "peppol Some company"), ran);
    }
}

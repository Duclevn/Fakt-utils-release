package com.facturxutils.desktop;

import com.facturxutils.core.PeppolDirectoryQuery;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.IndexRange;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Screen;
import org.fxmisc.richtext.model.TwoDimensional;
import org.fxmisc.richtext.model.TwoDimensional.Bias;

/**
 * The XML editor's right-click menu: Copy, Paste and a Peppol lookup of the selected text. When the
 * selection's line carries a four-digit {@code schemeID} (an ISO 6523 ICD, as on an EndpointID), the lookup
 * is the live check of {@code scheme:selection}; other text is searched in the Peppol Directory. Nothing is
 * sent until the user chooses the item.
 *
 * <p>{@link #lookupText(String, String, int)} decides what is sent and {@link #menuPosition} where the menu goes,
 * so both are tested without the JavaFX toolkit.
 */
final class XmlEditorMenu {
    /** The longest selection the item quotes in full; a longer one is cut with an ellipsis. */
    static final int LABEL_LENGTH = 40;

    /** The space between the selection and the menu above or below it. */
    static final double SELECTION_GAP = 4;

    private static final Pattern SCHEME_ID = Pattern.compile("schemeID\\s*=\\s*([\"'])([^\"']*)\\1");
    private static final Pattern ICD = Pattern.compile("\\d{4}");
    private static final Pattern WHITE_SPACE = Pattern.compile("\\s+");

    private XmlEditorMenu() {
    }

    /**
     * Gives the editor its right-click menu. {@code lookup} receives a participant ID or Directory search
     * text when the user chooses the lookup item.
     */
    static ContextMenu install(AccessibleCodeArea editor, Consumer<String> lookup) {
        MenuItem copy = new MenuItem(Messages.text("copy.action"));
        copy.setOnAction(event -> editor.copy());
        MenuItem paste = new MenuItem(Messages.text("paste"));
        paste.setOnAction(event -> editor.paste());
        MenuItem peppol = new MenuItem(Messages.text("peppol.lookup"));
        ContextMenu menu = new ContextMenu(copy, paste, new SeparatorMenuItem(), peppol);
        menu.setOnShowing(event -> {
            boolean selected = editor.getSelection().getLength() > 0;
            copy.setDisable(!selected);
            Clipboard clipboard = Clipboard.getSystemClipboard();
            paste.setDisable(!editor.isEditable() || !clipboard.hasString());
            String target = lookupText(editor);
            peppol.setText(itemText(target, selected));
            peppol.setDisable(target == null);
            peppol.setOnAction(done -> {
                if (target != null) {
                    lookup.accept(target);
                }
            });
        });
        // The menu is not the editor's own (setContextMenu): a popup takes its CSS from the node it is shown
        // for, and the editor's sheet (monospace face, zoomed size, every .text in the XML's ink) would style
        // its items. It is shown for the editor's container, so it looks like the card's other menus.
        //
        // JavaFX closes a menu on a mouse press only when no node has consumed the press, and the editor consumes
        // every press it gets: a click in the XML left the menu open until Esc. A press anywhere in the window
        // closes it now, before the editor sees it, and is used up by it, as JavaFX does with its own menus.
        Scene[] watched = new Scene[1];
        EventHandler<MouseEvent> pressElsewhere = press -> {
            press.consume();
            menu.hide();
        };
        menu.setOnHidden(event -> {
            if (watched[0] != null) {
                watched[0].removeEventFilter(MouseEvent.MOUSE_PRESSED, pressElsewhere);
                watched[0] = null;
            }
        });
        editor.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            event.consume();
            editor.requestFocus();
            Node anchor = editor.getParent() != null ? editor.getParent() : editor;
            if (anchor.getScene() == null) {
                return;
            }
            menu.hide();
            Point2D pointer = new Point2D(event.getScreenX(), event.getScreenY());
            menu.show(anchor, pointer.getX(), pointer.getY());
            place(menu, pointer, selectionOnScreen(editor));
            watched[0] = anchor.getScene();
            watched[0].addEventFilter(MouseEvent.MOUSE_PRESSED, pressElsewhere);
        });
        return menu;
    }

    /** The visible part of the editor's selection on the screen, or {@code null} when nothing selected shows. */
    private static Bounds selectionOnScreen(AccessibleCodeArea editor) {
        IndexRange selection = editor.getSelection();
        if (selection.getLength() == 0) {
            return null;
        }
        try {
            return editor.getCharacterBoundsOnScreen(selection.getStart(), selection.getEnd()).orElse(null);
        } catch (RuntimeException notLaidOut) {
            return null;
        }
    }

    /**
     * Moves the shown menu so that its box, not the shadow around it, is where {@link #menuPosition} puts it.
     * JavaFX placed the box itself about 9px up and to the left of the pointer, over the word that was clicked.
     */
    private static void place(ContextMenu menu, Point2D pointer, Bounds selection) {
        Node box = menu.getSkin() == null ? null : menu.getSkin().getNode();
        Bounds shown = box == null ? null : box.localToScreen(box.getLayoutBounds());
        if (shown == null) {
            return;
        }
        Rectangle2D screen = Screen.getScreensForRectangle(pointer.getX(), pointer.getY(), 1, 1).stream()
            .findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        Point2D target = menuPosition(pointer, selection, shown.getWidth(), shown.getHeight(), screen);
        menu.setX(menu.getX() + target.getX() - shown.getMinX());
        menu.setY(menu.getY() + target.getY() - shown.getMinY());
    }

    /**
     * Where the top-left corner of a {@code width} by {@code height} menu goes for a right-click at
     * {@code pointer}: at the pointer, unless the menu would cover the selection it acts on; then under the
     * selection, or above it when the screen has no room below. A selection too tall for either leaves the menu
     * at the pointer. The menu always stays on {@code screen}.
     */
    static Point2D menuPosition(Point2D pointer, Bounds selection, double width, double height, Rectangle2D screen) {
        double x = clamp(pointer.getX(), screen.getMinX(), screen.getMaxX() - width);
        double y = pointer.getY() + height <= screen.getMaxY() ? pointer.getY() : pointer.getY() - height;
        y = clamp(y, screen.getMinY(), screen.getMaxY() - height);
        if (selection != null && selection.intersects(x, y, width, height)) {
            double below = selection.getMaxY() + SELECTION_GAP;
            double above = selection.getMinY() - SELECTION_GAP - height;
            if (below + height <= screen.getMaxY()) {
                y = below;
            } else if (above >= screen.getMinY()) {
                y = above;
            }
        }
        return new Point2D(x, y);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, Math.max(min, max)));
    }

    /** What the lookup sends for the editor's current selection, or {@code null} when there is nothing to send. */
    static String lookupText(AccessibleCodeArea editor) {
        IndexRange selection = editor.getSelection();
        if (selection.getLength() == 0) {
            return null;
        }
        TwoDimensional.Position start = editor.offsetToPosition(selection.getStart(), Bias.Forward);
        int paragraph = start.getMajor();
        String line = paragraph < editor.getParagraphs().size() ? editor.getText(paragraph) : "";
        return lookupText(editor.getSelectedText(), line, start.getMinor());
    }

    /**
     * What the lookup sends for {@code selected}, which starts at {@code column} of {@code line}: the selection
     * itself when it is a participant ID; {@code scheme:selection} when the line has a four-digit schemeID
     * (the nearest one before the selection, else the first after it); otherwise the selection as Directory
     * search text. {@code null} for an empty selection, one that spans lines or one too long to search.
     */
    static String lookupText(String selected, String line, int column) {
        if (selected == null || selected.indexOf('\n') >= 0 || selected.indexOf('\r') >= 0) {
            return null;
        }
        String text = WHITE_SPACE.matcher(selected.strip()).replaceAll(" ");
        if (text.isEmpty()) {
            return null;
        }
        if (PeppolDirectoryQuery.looksLikeParticipantId(text)) {
            return text;
        }
        String scheme = schemeOnLine(line == null ? "" : line, column, column + selected.length());
        if (scheme != null && ICD.matcher(scheme).matches() && text.indexOf(' ') < 0) {
            return scheme + ":" + text;
        }
        return text.length() > PeppolDirectoryQuery.MAX_TEXT_LENGTH ? null : text;
    }

    /** The schemeID value nearest before {@code from} on the line, else the first one after {@code to}; null for none. */
    private static String schemeOnLine(String line, int from, int to) {
        Matcher matcher = SCHEME_ID.matcher(line);
        String before = null;
        String after = null;
        while (matcher.find()) {
            if (matcher.end() <= from) {
                before = matcher.group(2).strip();
            } else if (matcher.start() >= to && after == null) {
                after = matcher.group(2).strip();
            }
        }
        return before != null ? before : after;
    }

    /** The lookup item's words: what it will do with which text, or why it cannot use the selection. */
    static String itemText(String target, boolean selected) {
        if (target == null) {
            return selected ? Messages.text("peppol.lookup.select.one.line.up.to.format", PeppolDirectoryQuery.MAX_TEXT_LENGTH) : Messages.text("peppol.lookup");
        }
        String shown = target.length() > LABEL_LENGTH
            ? target.substring(0, LABEL_LENGTH - 1).strip() + "\u2026"
            : target;
        return LookupPage.isSearchText(target)
            ? Messages.text("search.peppol.directory.for.format", shown)
            : Messages.text("lookup.selection", shown);
    }
}

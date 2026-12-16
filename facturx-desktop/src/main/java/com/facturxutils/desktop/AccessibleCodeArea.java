package com.facturxutils.desktop;

import java.util.Optional;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.IndexRange;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.TwoDimensional.Bias;

/**
 * A CodeArea that screen readers can read. RichTextFX 0.11.7 answers none of
 * the text attributes, so a screen reader heard an empty, unnamed control.
 * This class answers the attributes the Windows text and value patterns ask
 * for (text, caret, selection, lines, character bounds) from the document.
 *
 * <p>A text area takes its accessible name only from a label that is linked to
 * it, so the area carries a hidden {@link #nameLabel()} that the caller must
 * place in the same scene, next to the editor.
 */
final class AccessibleCodeArea extends CodeArea {
    private final Label nameLabel;
    // The whole-document string is rebuilt on demand and only after an edit;
    // a screen reader can ask for it many times per keystroke.
    private String accessibleText;

    /**
     * Shows a newly loaded document. Its text is the starting point, not an edit: Undo must never
     * bring back the text of a document shown before it (another invoice, or an empty editor).
     */
    void loadDocument(String text) {
        replaceText(text == null ? "" : text);
        forgetUndoHistory();
    }

    void forgetUndoHistory() {
        getUndoManager().forgetHistory();
    }

    AccessibleCodeArea(String name) {
        setAccessibleRole(AccessibleRole.TEXT_AREA);
        nameLabel = new Label(name);
        nameLabel.setLabelFor(this);
        nameLabel.setVisible(false);
        nameLabel.setManaged(false);
        plainTextChanges().subscribe(change -> {
            accessibleText = null;
            notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        });
        selectionProperty().addListener((obs, oldSelection, newSelection) -> {
            notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTION_START);
            notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTION_END);
        });
        caretPositionProperty().addListener((obs, oldPosition, newPosition) ->
            notifyAccessibleAttributeChanged(AccessibleAttribute.CARET_OFFSET));
        editableProperty().addListener((obs, wasEditable, editable) ->
            notifyAccessibleAttributeChanged(AccessibleAttribute.EDITABLE));
    }

    /**
     * Copies the selection as plain text only. RichTextFX also puts its styled-document bytes on the
     * clipboard under a format of its own and reads them back on paste; the native desktop has no
     * serialization metadata for that path, so Ctrl+C and Ctrl+V did nothing there. XML is plain text anyway.
     */
    @Override
    public void copy() {
        IndexRange selection = getSelection();
        if (selection.getLength() == 0) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(getSelectedText());
        Clipboard.getSystemClipboard().setContent(content);
    }

    @Override
    public void cut() {
        if (!isEditable() || getSelection().getLength() == 0) {
            return;
        }
        copy();
        replaceSelection("");
    }

    /** Replaces the selection with the clipboard's text, line breaks as the editor keeps them (\n). */
    @Override
    public void paste() {
        if (!isEditable()) {
            return;
        }
        Clipboard clipboard = Clipboard.getSystemClipboard();
        String text = clipboard.hasString() ? clipboard.getString() : null;
        if (text != null && !text.isEmpty()) {
            replaceSelection(text.replace("\r\n", "\n").replace('\r', '\n'));
        }
    }

    /** The hidden label that names this editor; add it to the editor's container. */
    Label nameLabel() {
        return nameLabel;
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        return switch (attribute) {
            case TEXT -> text();
            case EDITABLE -> isEditable();
            case CARET_OFFSET -> getCaretPosition();
            case SELECTION_START -> getSelection().getStart();
            case SELECTION_END -> getSelection().getEnd();
            case LINE_FOR_OFFSET -> offsetToPosition(clampOffset((Integer) parameters[0]), Bias.Forward).getMajor();
            case LINE_START -> lineStart(clampLine((Integer) parameters[0]));
            case LINE_END -> {
                int line = clampLine((Integer) parameters[0]);
                yield lineStart(line) + getParagraphLength(line);
            }
            case BOUNDS_FOR_RANGE -> boundsForRange((Integer) parameters[0], (Integer) parameters[1]);
            case OFFSET_AT_POINT -> offsetAtPoint((Point2D) parameters[0]);
            case FONT -> font();
            default -> super.queryAccessibleAttribute(attribute, parameters);
        };
    }

    private String text() {
        if (accessibleText == null) {
            accessibleText = getText();
        }
        return accessibleText;
    }

    private int clampOffset(int offset) {
        return Math.max(0, Math.min(offset, getLength()));
    }

    private int clampLine(int line) {
        return Math.max(0, Math.min(line, getParagraphs().size() - 1));
    }

    private int lineStart(int line) {
        return getAbsolutePosition(line, 0);
    }

    /** Screen bounds of the characters from start to end, both included, as TextArea reports them. */
    private Bounds[] boundsForRange(int start, int endInclusive) {
        int from = clampOffset(start);
        int to = clampOffset(endInclusive + 1);
        if (to <= from) {
            return null;
        }
        try {
            Optional<Bounds> bounds = getCharacterBoundsOnScreen(from, to);
            return bounds.map(value -> new Bounds[] {value}).orElse(null);
        } catch (RuntimeException outsideViewport) {
            // The range is not laid out (scrolled away), so it has no bounds to report.
            return null;
        }
    }

    private Integer offsetAtPoint(Point2D screenPoint) {
        Point2D local = screenPoint == null ? null : screenToLocal(screenPoint);
        if (local == null) {
            return 0;
        }
        try {
            return hit(local.getX(), local.getY()).getInsertionIndex();
        } catch (RuntimeException outsideViewport) {
            return 0;
        }
    }

    private Font font() {
        Node text = lookup(".text");
        return text instanceof Text textNode ? textNode.getFont() : Font.getDefault();
    }
}

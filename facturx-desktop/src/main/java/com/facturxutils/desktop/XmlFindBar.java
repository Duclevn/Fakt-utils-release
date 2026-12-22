package com.facturxutils.desktop;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.IndexRange;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;

/**
 * The Ctrl+F find bar of one XML editor, with the Replace row that its arrow (or Ctrl+H) opens. Each
 * editor (the invoice XML and every generated tab) has its own bar, query and match position.
 */
final class XmlFindBar {
    private static final long SEARCH_DEBOUNCE_MILLIS = 200;

    private final CodeArea editor;
    private final TextField field = new TextField();
    private final Button previousButton = DesktopUi.iconButton(DesktopUi.UP_ICON, Messages.text("previous.match"));
    private final Button nextButton = DesktopUi.iconButton(DesktopUi.DOWN_ICON, Messages.text("next.match"));
    private final Button closeButton = DesktopUi.iconButton(DesktopUi.CLOSE_ICON, Messages.text("close.find"));
    private final Label statusLabel = new Label("");
    private final Button toggleButton = DesktopUi.iconButton(DesktopUi.NEXT_ICON, Messages.text("toggle.replace"));
    private final TextField replaceField = new TextField();
    private final Label replaceLabel = new Label(Messages.text("replace"));
    private final Button replaceButton = new Button(Messages.text("replace"));
    private final Button replaceAllButton = new Button(Messages.text("replace.all"));
    private final XmlFindBarPane bar;
    private boolean replaceOpen;
    // "5 replaced", shown once by the rescan that the replacement itself triggers.
    private String replacedNote;
    private PauseTransition refreshPause;
    private boolean jumpPending;
    private int[] matchStarts;
    private String matchQuery;

    XmlFindBar(CodeArea editor) {
        this.editor = editor;
        field.setPromptText(Messages.text("find.in.xml"));
        // The prompt says what the field is for; the label only names it for screen readers.
        Label findLabel = new Label(Messages.text("find"));
        findLabel.setLabelFor(field);
        findLabel.setVisible(false);
        findLabel.setManaged(false);
        previousButton.setTooltip(new Tooltip(Messages.text("previous.match.shift.enter")));
        nextButton.setTooltip(new Tooltip(Messages.text("next.match.enter")));
        closeButton.setTooltip(new Tooltip(Messages.text("close.find.esc")));
        for (Button button : new Button[] {previousButton, nextButton, closeButton}) {
            button.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        }
        replaceField.setPromptText(Messages.text("replace"));
        replaceLabel.setLabelFor(replaceField);
        replaceLabel.setVisible(false);
        replaceLabel.setManaged(false);
        toggleButton.setTooltip(new Tooltip(Messages.text("show.replace.ctrl.h")));
        toggleButton.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        replaceButton.setTooltip(new Tooltip(Messages.text("replace.this.match.and.go.to.the")));
        replaceAllButton.setTooltip(new Tooltip(Messages.text("replace.every.match")));
        for (Button button : new Button[] {replaceButton, replaceAllButton}) {
            button.getStyleClass().add(DesktopUi.QUIET_BUTTON);
            // Nothing to replace without a query, and nothing may change in a read-only editor.
            button.disableProperty().bind(editor.editableProperty().not().or(field.textProperty().isEmpty()));
        }
        replaceField.disableProperty().bind(editor.editableProperty().not());
        bar = new XmlFindBarPane(findLabel, toggleButton, field, previousButton, nextButton, closeButton,
            statusLabel, replaceLabel, replaceField, replaceButton, replaceAllButton);
        setReplaceOpen(false);

        previousButton.setOnAction(event -> jumpToPreviousMatch());
        nextButton.setOnAction(event -> jumpToNextMatch());
        closeButton.setOnAction(event -> hide());
        toggleButton.setOnAction(event -> setReplaceOpen(!replaceOpen));
        replaceButton.setOnAction(event -> replaceCurrent());
        replaceAllButton.setOnAction(event -> replaceAll());
        replaceField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                replaceCurrent();
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                hide();
                event.consume();
            }
        });
        // Typing waits for the same pause as edits do; Enter and Shift+Enter stay immediate.
        field.textProperty().addListener((obs, oldText, newText) -> {
            jumpPending = true;
            restartPause();
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                flushPendingJump();
                if (event.isShiftDown()) {
                    jumpToPreviousMatch();
                } else {
                    jumpToNextMatch();
                }
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                hide();
                event.consume();
            }
        });
        editor.plainTextChanges().subscribe(change -> {
            matchStarts = null;
            scheduleRefreshAfterEdit();
        });

        statusLabel.getStyleClass().add("xml-search-status");
        // JavaFX raises no event when the field's help changes, so a screen reader
        // can also Tab to the result itself; it is a stop only while it has one.
        statusLabel.focusTraversableProperty().bind(
            Platform.accessibilityActiveProperty().and(statusLabel.textProperty().isNotEmpty()));
        bar.getStyleClass().add("xml-search-bar");
        // A floating card: it keeps its own height and is no wider than the compact group.
        bar.setPadding(new Insets(8, 10, 8, 8));
        bar.setMaxHeight(Region.USE_PREF_SIZE);
        bar.setVisible(false);
        bar.setManaged(false);
    }

    Pane node() {
        return bar;
    }

    /** The toolbar's Find button: opens the bar, or closes it when it is already open. */
    void toggle() {
        if (bar.isVisible()) {
            hide();
        } else {
            show();
        }
    }

    /** Ctrl+H: opens the bar with the Replace row. */
    void showReplace() {
        setReplaceOpen(true);
        show();
    }

    /** Opens or closes the Replace row under the field; the arrow turns down while it is open. */
    private void setReplaceOpen(boolean open) {
        replaceOpen = open;
        for (var node : new Node[] {replaceField, replaceButton, replaceAllButton}) {
            node.setVisible(open);
            node.setManaged(open);
        }
        toggleButton.getGraphic().setRotate(open ? 90 : 0);
        toggleButton.getTooltip().setText(open ? Messages.text("hide.replace.ctrl.h") : Messages.text("show.replace.ctrl.h"));
        bar.requestLayout();
    }

    void show() {
        bar.setVisible(true);
        bar.setManaged(true);
        field.requestFocus();
        field.selectAll();
        refresh(false);
    }

    void hide() {
        if (refreshPause != null) {
            refreshPause.stop();
        }
        jumpPending = false;
        bar.setVisible(false);
        bar.setManaged(false);
        editor.requestFocus();
    }

    /**
     * Edits only rescan the document while the find bar is open, and then at
     * most once per pause, so typing in a large invoice never runs a full-text
     * scan per keystroke on the JavaFX thread.
     */
    private void scheduleRefreshAfterEdit() {
        if (XmlTextSearch.shouldRescanAfterEdit(bar.isVisible(), field.getText())) {
            restartPause();
        }
    }

    private void restartPause() {
        if (refreshPause == null) {
            refreshPause = new PauseTransition(Duration.millis(SEARCH_DEBOUNCE_MILLIS));
            refreshPause.setOnFinished(event -> {
                boolean jump = jumpPending;
                jumpPending = false;
                if (bar.isVisible()) {
                    refresh(jump);
                }
            });
        }
        refreshPause.playFromStart();
    }

    /** Applies a typed query at once, so Enter right after typing steps from the first match. */
    private void flushPendingJump() {
        if (jumpPending) {
            refreshPause.stop();
            jumpPending = false;
            refresh(true);
        }
    }

    /**
     * The match starts for the current text and query, found in one walk and
     * reused by the status and every Next/Previous step until either changes.
     */
    private int[] matches() {
        String query = field.getText();
        if (matchStarts == null || !query.equals(matchQuery)) {
            matchStarts = XmlTextSearch.matchStarts(editor.getText(), query);
            matchQuery = query;
        }
        return matchStarts;
    }

    private void refresh(boolean jumpToFirstMatch) {
        String query = field.getText();
        boolean hasQuery = query != null && !query.isEmpty();
        int[] starts = hasQuery ? matches() : new int[0];
        previousButton.setDisable(starts.length == 0);
        nextButton.setDisable(starts.length == 0);

        if (replacedNote != null) {
            setStatus(replacedNote);
            replacedNote = null;
            return;
        }
        if (!hasQuery) {
            setStatus("");
            return;
        }
        if (starts.length == 0) {
            setStatus(Messages.text("no.matches"));
            return;
        }

        if (jumpToFirstMatch) {
            selectMatch(starts[0], query.length());
        }
        updateStatus(starts);
    }

    private void updateStatus(int[] starts) {
        int number = XmlTextSearch.matchNumber(starts, editor.getSelection().getStart());
        setStatus(number + " / " + starts.length);
    }

    /**
     * The field names its result in its accessible help, so a screen reader
     * reads "No matches" or "2 / 5" with the field, and the result label
     * carries the same name when it is reached with Tab.
     */
    private void setStatus(String text) {
        String accessibleResult = text.isEmpty() ? null : Messages.text("find.result.format", text);
        statusLabel.setText(text);
        statusLabel.setAccessibleText(accessibleResult);
        field.setAccessibleHelp(accessibleResult);
    }

    private void jumpToNextMatch() {
        String query = field.getText();
        if (query == null || query.isEmpty()) {
            return;
        }
        int[] starts = matches();
        int from = Math.max(editor.getSelection().getEnd(), editor.getCaretPosition());
        int match = XmlTextSearch.nextMatch(starts, from);
        if (match >= 0) {
            selectMatch(match, query.length());
            updateStatus(starts);
        }
    }

    private void jumpToPreviousMatch() {
        String query = field.getText();
        if (query == null || query.isEmpty()) {
            return;
        }
        int[] starts = matches();
        int from = Math.min(editor.getSelection().getStart(), editor.getCaretPosition()) - 1;
        int match = XmlTextSearch.previousMatch(starts, from);
        if (match >= 0) {
            selectMatch(match, query.length());
            updateStatus(starts);
        }
    }

    /**
     * Replace: when the selection is a match, it is replaced and the next match is selected; otherwise the
     * next match is selected first, so the first press shows what the second will change.
     */
    void replaceCurrent() {
        String query = field.getText();
        if (!editor.isEditable() || query == null || query.isEmpty()) {
            return;
        }
        IndexRange selection = editor.getSelection();
        if (XmlTextSearch.isMatch(editor.getText(), selection.getStart(), selection.getEnd(), query)) {
            editor.replaceSelection(replaceField.getText());
        }
        jumpToNextMatch();
    }

    /** Replace all: every match in one edit, so a single Ctrl+Z undoes them all. */
    void replaceAll() {
        String query = field.getText();
        if (!editor.isEditable() || query == null || query.isEmpty()) {
            return;
        }
        int[] starts = matches();
        if (starts.length == 0) {
            return;
        }
        String replacement = replaceField.getText();
        // Last match first, so each position is still where the search found it.
        var changes = editor.createMultiChange(starts.length);
        for (int index = starts.length - 1; index >= 0; index--) {
            changes.replaceTextAbsolutely(starts[index], starts[index] + query.length(), replacement);
        }
        changes.commit();
        replacedNote = Messages.text("find.replaced", starts.length);
        setStatus(replacedNote);
    }

    /** For tests: the query and the replacement as if typed. */
    void setTexts(String query, String replacement) {
        field.setText(query);
        replaceField.setText(replacement);
    }

    /** For tests: what the count shows. */
    String statusText() {
        return statusLabel.getText();
    }

    private void selectMatch(int start, int length) {
        editor.selectRange(start, start + length);
        editor.requestFollowCaret();
    }
}

package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.DoubleProperty;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;

/**
 * One XML editor screen: a toolbar, the find bar and the editor. The invoice's
 * XML tab and every generated or converted tab are built here, so they look
 * and behave alike.
 *
 * <p>The toolbar is one row with two ends. Document actions (Pretty print, Copy, ...)
 * sit on the left as outlined buttons. Find and the caller's closing controls
 * (the one filled primary action, Close tab) stay together on the right; Find
 * folds into "⋯" when the row is narrow. The text-size stepper is handed to
 * the Document card's header ({@link #viewControls(Node)}), beside where the
 * PDF views keep their zoom.
 */
final class XmlEditorPane {
    private static final KeyCodeCombination FIND_SHORTCUT = new KeyCodeCombination(
        KeyCode.F,
        KeyCombination.SHORTCUT_DOWN);

    private static final KeyCodeCombination REPLACE_SHORTCUT = new KeyCodeCombination(
        KeyCode.H,
        KeyCombination.SHORTCUT_DOWN);

    /** The floating find bar's distance from the editor's top edge, and from its right edge (clear of the scrollbar). */
    private static final double FIND_BAR_TOP = 8;
    private static final double FIND_BAR_RIGHT = 22;

    private static Boolean cascadiaMono;

    private XmlEditorPane() {
    }

    /** Cascadia Mono 12.6px, or Consolas when the machine has no Cascadia Mono. */
    private static boolean hasCascadiaMono() {
        if (cascadiaMono == null) {
            cascadiaMono = Font.getFamilies().contains("Cascadia Mono");
        }
        return cascadiaMono;
    }

    /**
     * @param header shown above the toolbar, or {@code null}
     * @param actions document actions; they become quiet buttons
     * @param closing controls after Find, styled by the caller
     */
    static VBox create(
        AccessibleCodeArea editor,
        XmlFindBar findBar,
        DoubleProperty zoom,
        String editorHelp,
        Node header,
        List<Button> actions,
        List<? extends Node> closing
    ) {
        return create(editor, findBar, zoom, editorHelp, header, actions, closing, null);
    }

    /**
     * Like the other overload, with a layer drawn over the editor (the finding card and its marks),
     * or {@code null} for none. The layer is a sibling of the editor, never part of its text.
     */
    static VBox create(
        AccessibleCodeArea editor,
        XmlFindBar findBar,
        DoubleProperty zoom,
        String editorHelp,
        Node header,
        List<Button> actions,
        List<? extends Node> closing,
        Pane overlay
    ) {
        editor.setWrapText(false);
        editor.setAccessibleHelp(editorHelp);
        editor.getStyleClass().add("xml-editor");
        if (hasCascadiaMono()) {
            editor.getStyleClass().add("xml-font-cascadia");
        }
        editor.setParagraphGraphicFactory(XmlFolding.of(editor).gutter());

        VirtualizedScrollPane<CodeArea> editorScroll = new VirtualizedScrollPane<>(editor);
        editorScroll.getStyleClass().add("xml-editor-scroll");

        // Float over normal editors. In a short viewport reserve a strip above the text.
        Pane bar = findBar.node();
        StackPane editorNode = new StackPane(editorScroll) {
            @Override
            protected void layoutChildren() {
                if (!bar.isVisible()) {
                    super.layoutChildren();
                    return;
                }
                layoutInArea(bar, 0, 0, getWidth(), getHeight(), -1, getMargin(bar),
                    true, true, HPos.RIGHT, VPos.TOP);
                double strip = bar.getHeight() + 2 * FIND_BAR_TOP;
                boolean dock = getHeight() < 2 * strip + 32 * DesktopUi.interfaceZoom().get();
                double top = dock ? strip : 0;
                double room = Math.max(0, getHeight() - top);
                editorScroll.resizeRelocate(0, top, getWidth(), room);
                if (overlay != null && overlay.isManaged()) {
                    overlay.resizeRelocate(0, top, getWidth(), room);
                }
                if (dock) {
                    return;
                }
                // RichTextFX reports selection geometry in screen coordinates, including horizontal scroll.
                // Always compare against the normal top position, even when the bar was below the last hit.
                var selected = editor.getSelectionBounds().map(this::screenToLocal).orElse(null);
                if (selected != null && selected.intersects(bar.getLayoutX(), bar.getLayoutY(),
                        bar.getWidth(), bar.getHeight())) {
                    double bottom = getHeight() - bar.getHeight() - FIND_BAR_TOP;
                    bar.relocate(bar.getLayoutX(), Math.max(0, bottom));
                }
            }
        };
        editor.selectionBoundsProperty().addListener((obs, oldBounds, bounds) -> {
            if (bar.isVisible()) {
                editorNode.requestLayout();
            }
        });
        if (overlay != null) {
            editorNode.getChildren().add(overlay);
        }
        StackPane.setMargin(bar, new Insets(FIND_BAR_TOP, FIND_BAR_RIGHT, 0, 0));
        editorNode.getChildren().add(bar);
        editorNode.setMinHeight(0);
        VBox box = new VBox();
        if (header != null) {
            box.getChildren().add(header);
        }
        // Format, Copy, Find and the text size share the Document card's header row with the tabs
        // (see viewControls); the XML has no toolbar row of its own.
        box.getChildren().addAll(editorNode, editor.nameLabel());
        box.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (FIND_SHORTCUT.match(event)) {
                findBar.show();
                event.consume();
            } else if (REPLACE_SHORTCUT.match(event)) {
                findBar.showReplace();
                event.consume();
            }
        });
        VBox.setVgrow(editorNode, Priority.ALWAYS);
        box.getStyleClass().add("content-pane");
        box.getProperties().put(VIEW_CONTROLS_KEY, viewControls(editor, zoom, findBar, actions, closing));
        return box;
    }

    /** The text-size controls of one XML screen, for the right of the Document card's header. */
    record ViewControls(List<Node> controls, MenuButton more, List<FoldingToolbar.Stage> stages) {
    }

    private static final String VIEW_CONTROLS_KEY = "peppol-utils.xml-view-controls";

    /**
     * The text-size controls of a screen {@link #create} built, or {@code null} for any other node.
     * They are made once per screen, so showing the screen again does not add listeners.
     */
    static ViewControls viewControls(Node screen) {
        return screen == null ? null
            : screen.getProperties().get(VIEW_CONTROLS_KEY) instanceof ViewControls controls ? controls : null;
    }

    /**
     * The XML's controls for the right of the Document card's header: Pretty print and Copy, the closing
     * controls (the primary action of a generated tab), Find, and the text-size stepper last, where
     * the PDF views have their zoom. As the header narrows, Find, then the stepper, then Pretty print and
     * Copy fold into the "⋯" menu; the closing controls stay.
     */
    private static ViewControls viewControls(
        CodeArea editor,
        DoubleProperty zoom,
        XmlFindBar findBar,
        List<Button> actions,
        List<? extends Node> closing
    ) {
        // Pretty print and Copy are quiet buttons with an icon and a word, like Find and the stepper;
        // a hairline divides these document actions from the view controls.
        Button findButton = DesktopUi.iconButton(DesktopUi.SEARCH_ICON, Messages.text("find.in.xml"));
        findButton.setTooltip(new Tooltip(Messages.text("find.in.xml.ctrl.f")));
        findButton.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        findButton.setOnAction(event -> findBar.toggle());
        HBox stepper = XmlEditorZoomControls.create(editor, zoom);
        Region gap = new Region();
        gap.getStyleClass().add("toolbar-divider");
        MenuButton more = FoldingToolbar.moreButton(Messages.text("more.xml.tools"), Messages.text("find.text.size"));

        List<MenuItem> actionItems = new ArrayList<>();
        for (Button action : actions) {
            String label = action.getAccessibleText() != null ? action.getAccessibleText() : action.getText();
            MenuItem item = new MenuItem(label);
            item.setOnAction(event -> action.fire());
            item.disableProperty().bind(action.disableProperty());
            actionItems.add(item);
        }
        MenuItem find = new MenuItem(Messages.text("find.in.xml"));
        find.setOnAction(event -> findBar.toggle());
        MenuItem replace = new MenuItem(Messages.text("replace.in.xml"));
        replace.setOnAction(event -> findBar.showReplace());
        MenuItem smaller = new MenuItem(Messages.text("smaller.text"));
        smaller.setOnAction(event -> zoom.set(zoom.get() - XmlEditorZoomControls.ZOOM_STEP));
        MenuItem larger = new MenuItem(Messages.text("larger.text"));
        larger.setOnAction(event -> zoom.set(zoom.get() + XmlEditorZoomControls.ZOOM_STEP));

        List<Node> all = new ArrayList<>(actions);
        all.addAll(closing);
        all.addAll(List.of(gap, findButton, stepper, more));

        List<Node> everything = new ArrayList<>(actions);
        everything.addAll(closing);
        everything.addAll(List.of(gap, findButton, stepper));
        List<Node> noFind = new ArrayList<>(actions);
        noFind.addAll(closing);
        noFind.addAll(List.of(gap, stepper, more));
        List<Node> noStepper = new ArrayList<>(actions);
        noStepper.addAll(closing);
        noStepper.add(more);
        List<Node> closingOnly = new ArrayList<>(closing);
        closingOnly.add(more);
        List<MenuItem> folded = new ArrayList<>(actionItems);
        folded.addAll(List.of(find, replace, smaller, larger));
        return new ViewControls(all, more, List.of(
            new FoldingToolbar.Stage(everything, List.of()),
            new FoldingToolbar.Stage(noFind, List.of(find, replace)),
            new FoldingToolbar.Stage(noStepper, List.of(find, replace, smaller, larger)),
            new FoldingToolbar.Stage(closingOnly, folded)));
    }
}
package com.facturxutils.desktop;

import com.facturxutils.core.PeppolCompatibility;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolService;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.collections.SetChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * Production/Test environment switch of the participant lookup screen. Accessible
 * text reports compatibility with the currently opened invoice's document type and
 * process.
 */
final class PeppolEnvironmentSelector {
    /** A circle with a bar: the participant is not registered on that network. */
    private static final String NOT_REGISTERED_ICON = "M7 13v-2h10v2H7Zm5 9q-2.075 0 -3.9 -0.787T4.925 19.075q-1.35 -1.35 -2.137 -3.175T2 12q0 -2.075 0.788 -3.9T4.925 4.925q1.35 -1.35 3.175 -2.137T12 2q2.075 0 3.9 0.788T19.075 4.925q1.35 1.35 2.138 3.175T22 12q0 2.075 -0.787 3.9T19.075 19.075q-1.35 1.35 -3.175 2.138T12 22Zm0 -2q3.35 0 5.675 -2.325t2.325 -5.675q0 -3.35 -2.325 -5.675t-5.675 -2.325q-3.35 0 -5.675 2.325t-2.325 5.675q0 3.35 2.325 5.675t5.675 2.325Zm0 -8Z";
    private static final String NOT_CHECKED_ICON =
        "M12 2C6.48 2 2 6.48 2 12S6.48 22 12 22S22 17.52 22 12S17.52 2 12 2ZM17 13H7V11H17V13Z";
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    private final PeppolService peppolService;
    private final Supplier<String> invoiceDocumentType;
    private final Supplier<String> invoiceProcess;

    PeppolEnvironmentSelector(PeppolService peppolService,
        Supplier<String> invoiceDocumentType,
        Supplier<String> invoiceProcess) {
        this.peppolService = peppolService;
        this.invoiceDocumentType = invoiceDocumentType;
        this.invoiceProcess = invoiceProcess;
    }

    /**
     * Two equal cards in one row: the environment radio, then the registration mark and the
     * short state beside it, or under the name in a card too narrow for one line. The radio stays the focus and accessibility node; the card is the
     * click target.
     */
    GridPane render(EnumMap<PeppolEnvironment, PeppolLookupResult> results,
        PeppolEnvironment selectedEnvironment,
        Consumer<PeppolEnvironment> onSelected,
        boolean checking) {
        GridPane selector = new GridPane();
        selector.setMinWidth(0);
        selector.setMaxWidth(Double.MAX_VALUE);
        selector.getStyleClass().addAll("peppol-environment-selector", "environment-segments");
        ToggleGroup group = new ToggleGroup();
        List<EnvironmentCard> row = new ArrayList<>();
        int column = 0;
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            ColumnConstraints share = new ColumnConstraints();
            share.setPercentWidth(100.0 / PeppolEnvironment.values().length);
            share.setHgrow(Priority.ALWAYS);
            selector.getColumnConstraints().add(share);
            PeppolLookupResult result = results.get(environment);
            HBox card = optionCard(environment, result, group, environment == selectedEnvironment,
                onSelected, checking, row);
            card.setMinWidth(0);
            card.setMaxWidth(Double.MAX_VALUE);
            GridPane.setFillWidth(card, true);
            selector.add(card, column++, 0);
        }
        return selector;
    }

    private HBox optionCard(PeppolEnvironment environment, PeppolLookupResult result,
        ToggleGroup group, boolean selected, Consumer<PeppolEnvironment> onSelected,
        boolean checking, List<EnvironmentCard> row) {
        RadioButton button = new RadioButton(Messages.environment(environment));
        button.setToggleGroup(group);
        button.setSelected(selected);
        button.setWrapText(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.getStyleClass().add("peppol-environment-option");
        button.setAccessibleText(accessibleText(environment, result, checking));
        // The card takes the pointer, so the radio never competes with it for the click.
        button.setMouseTransparent(true);
        FocusKeeper.tag(button, "peppol-environment:" + environment.name());
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
            }
            onSelected.accept(environment);
        });

        Label state = new Label(stateLabel(result, checking));
        state.getStyleClass().add("peppol-environment-state-text");
        Node mark = checking && result == null
            ? DesktopUi.zoomedSize(new StackPane(new ProgressIndicator()), 14, 14)
            : registrationCue(result, checking);
        EnvironmentCard card = new EnvironmentCard(button, mark, state, Messages.text("not.registered"), row);
        configureSegment(card, button);
        // The failure reason stays in this tooltip and in the result body, never in the card.
        Tooltip.install(card, new Tooltip(Messages.text("label.value", Messages.environment(environment),
            PeppolDetailsView.formatPeppolRegistration(result, checking))));
        return card;
    }

    /** The short state on the card's second line. A failure reason never appears here. */
    static String stateLabel(PeppolLookupResult result, boolean checking) {
        return result == null
            ? PeppolDetailsView.formatPeppolRegistration(null, checking)
            : PeppolDetailsView.formatPeppolRegistrationState(result);
    }

    /** Pointer and keyboard focus belong to the same radio in lookup and Directory results. */
    static void configureSegment(HBox card, RadioButton button) {
        card.getStyleClass().addAll("peppol-environment-card", "environment-segment");
        card.pseudoClassStateChanged(SELECTED, button.isSelected());
        button.selectedProperty().addListener((obs, was, now) ->
            card.pseudoClassStateChanged(SELECTED, now));
        // FocusRing marks the radio; the card draws the ring, so the whole option shows focus.
        button.getPseudoClassStates().addListener((SetChangeListener<PseudoClass>) change -> {
            if (FocusRing.FOCUS_RING.equals(change.getElementAdded())) {
                card.pseudoClassStateChanged(FocusRing.FOCUS_RING, true);
            } else if (FocusRing.FOCUS_RING.equals(change.getElementRemoved())) {
                card.pseudoClassStateChanged(FocusRing.FOCUS_RING, false);
            }
        });
        card.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                button.requestFocus();
                button.fire();
            }
        });
    }

    /** A drawn mark, so the registration state is never carried by the label tint alone. */
    private static StackPane registrationCue(PeppolLookupResult result, boolean checking) {
        String iconPath;
        String styleClass;
        String accessibleText;
        if (result == null) {
            iconPath = checking ? DesktopUi.PENDING_ICON : NOT_CHECKED_ICON;
            styleClass = "peppol-registration-neutral";
            accessibleText = checking ? Messages.text("checking") : Messages.text("not.checked");
        } else {
            switch (result.status()) {
                case REGISTERED -> {
                    iconPath = DesktopUi.CHECK_ICON;
                    styleClass = "peppol-registration-registered";
                    accessibleText = Messages.text("registered");
                }
                case NOT_REGISTERED -> {
                    // Not being registered on a network is an answer, not a warning: a quiet grey mark.
                    iconPath = NOT_REGISTERED_ICON;
                    styleClass = "peppol-registration-neutral";
                    accessibleText = Messages.text("not.registered");
                }
                case LOOKUP_FAILED -> {
                    iconPath = DesktopUi.ERROR_ICON;
                    styleClass = "peppol-registration-neutral";
                    accessibleText = Messages.text("lookup.failed");
                }
                default -> {
                    iconPath = DesktopUi.INFO_ICON;
                    styleClass = "peppol-registration-neutral";
                    accessibleText = Messages.text("unknown");
                }
            }
        }
        SVGPath icon = DesktopUi.statusIcon(iconPath, "peppol-registration-icon");
        icon.getStyleClass().add(styleClass);
        StackPane cue = DesktopUi.zoomedSize(new StackPane(icon), 14, 14);
        cue.setMouseTransparent(true);
        cue.setAccessibleText(accessibleText);
        return cue;
    }

    /**
     * The environment name, then the state mark with its short text. When the whole line fits
     * every card of the row it is one line; otherwise the mark and the text go on a second line
     * under the name. Every card of the row takes the same arrangement, so the two cards always
     * agree, and the state text is never hidden, cut or wrapped.
     */
    static final class EnvironmentCard extends HBox {
        /** Space between the name and the state when they stack, in pixels at 100% zoom. */
        private static final double LINE_GAP = 2;

        private final Node name;
        private final Node mark;
        private final javafx.scene.text.Text longestState;
        private final HBox state;
        private final Region spacer = new Region();

        private final List<EnvironmentCard> row;
        private Boolean stacked;

        EnvironmentCard(Node name, Node mark, Label stateText, String reservedState, List<EnvironmentCard> row) {
            this.row = row;
            row.add(this);
            this.name = name;
            this.mark = mark;
            longestState = new javafx.scene.text.Text(reservedState);
            longestState.fontProperty().bind(stateText.fontProperty());
            HBox.setHgrow(spacer, Priority.ALWAYS);
            state = new HBox(stateText);
            if (mark != null) {
                state.getChildren().addFirst(mark);
            }
            state.getStyleClass().add("peppol-environment-state");
            state.setMinWidth(Region.USE_PREF_SIZE);
            setAlignment(Pos.CENTER_LEFT);
            getChildren().addAll(name, spacer, state);
        }

        /** Decide once per width, even as Checking becomes Registered or Not registered. */
        private double fullWidth() {
            return snappedLeftInset() + snappedRightInset()
                + name.prefWidth(-1) + 2 * getSpacing() + (mark == null ? 0 : mark.prefWidth(-1) + state.getSpacing())
                + Math.ceil(longestState.getLayoutBounds().getWidth());
        }

        /** True when a card of the row this wide cannot hold the whole line. */
        private boolean stacks(double width) {
            if (!(width > 0)) {
                return false;
            }
            double needed = 0;
            for (EnvironmentCard card : row) {
                needed = Math.max(needed, card.fullWidth());
            }
            return width < needed;
        }

        @Override
        protected double computeMinWidth(double height) {
            return snappedLeftInset() + snappedRightInset()
                + Math.max(name.minWidth(-1), state.prefWidth(-1));
        }

        @Override
        protected double computePrefHeight(double width) {
            // The grid asks without a width; the card's width from the last layout answers, and a
            // change of arrangement asks the grid for another pass (see layoutChildren).
            if (!stacks(getWidth())) {
                return super.computePrefHeight(width);
            }
            return snappedTopInset() + snappedBottomInset()
                + name.prefHeight(-1) + LINE_GAP * DesktopUi.interfaceZoom().get() + state.prefHeight(-1);
        }

        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override
        protected void layoutChildren() {
            boolean stack = stacks(getWidth());
            if (stacked == null || stacked != stack) {
                stacked = stack;
                // The other card decides on the same widths; let it and the row follow.
                for (EnvironmentCard card : row) {
                    if (card != this) {
                        card.requestLayout();
                    }
                }
                if (getParent() != null) {
                    getParent().requestLayout();
                }
            }
            if (!stack) {
                super.layoutChildren();
                return;
            }
            double left = snappedLeftInset();
            double top = snappedTopInset();
            double width = Math.max(0, getWidth() - left - snappedRightInset());
            double nameHeight = name.prefHeight(-1);
            double nameWidth = Math.min(width, Math.max(name.minWidth(-1), name.prefWidth(-1)));
            name.resizeRelocate(left, top, nameWidth, nameHeight);
            spacer.resizeRelocate(left, top, 0, 0);
            double stateWidth = Math.min(width, state.prefWidth(-1));
            state.resizeRelocate(left, top + nameHeight + LINE_GAP * DesktopUi.interfaceZoom().get(), stateWidth,
                state.prefHeight(-1));
        }
    }

    private String accessibleText(PeppolEnvironment environment,
        PeppolLookupResult result, boolean checking) {
        String registration = PeppolDetailsView.formatPeppolRegistration(result, checking);
        PeppolCompatibility compatibility = result == null
            ? peppolService.compatibility(invoiceDocumentType.get(), invoiceProcess.get(),
                List.of(), checking)
            : peppolService.compatibility(invoiceDocumentType.get(), invoiceProcess.get(),
                List.of(result), false);
        return Messages.text("lookup.summary", Messages.environment(environment), registration,
            PeppolDetailsView.formatPeppolDocumentSupport(compatibility.documentTypeStatus()),
            PeppolDetailsView.formatPeppolEndpointSupport(compatibility.processEndpointStatus()));
    }
}

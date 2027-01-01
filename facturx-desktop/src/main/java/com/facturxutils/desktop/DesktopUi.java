package com.facturxutils.desktop;

import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.PeppolStatus;
import java.util.List;
import java.util.Locale;
import javafx.application.Platform;
import javafx.beans.binding.DoubleExpression;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import javafx.scene.text.TextBoundsType;

/** Shared JavaFX building blocks and invoice display labels for the workbench screens. */
final class DesktopUi {
    static final String INFO_ICON = "M11 17h2v-6h-2v6Zm1 -8q0.425 0 0.713 -0.287T13 8q0 -0.425 -0.287 -0.712T12 7q-0.425 0 -0.712 0.288T11 8q0 0.425 0.288 0.713T12 9Zm0 13q-2.075 0 -3.9 -0.787T4.925 19.075q-1.35 -1.35 -2.137 -3.175T2 12q0 -2.075 0.788 -3.9T4.925 4.925q1.35 -1.35 3.175 -2.137T12 2q2.075 0 3.9 0.788T19.075 4.925q1.35 1.35 2.138 3.175T22 12q0 2.075 -0.787 3.9T19.075 19.075q-1.35 1.35 -3.175 2.138T12 22Zm0 -2q3.35 0 5.675 -2.325t2.325 -5.675q0 -3.35 -2.325 -5.675t-5.675 -2.325q-3.35 0 -5.675 2.325t-2.325 5.675q0 3.35 2.325 5.675t5.675 2.325Zm0 -8Z";
    static final String ERROR_ICON = "m8.4 17 3.6 -3.6 3.6 3.6 1.4 -1.4 -3.6 -3.6 3.6 -3.6 -1.4 -1.4 -3.6 3.6 -3.6 -3.6 -1.4 1.4 3.6 3.6 -3.6 3.6 1.4 1.4ZM12 22q-2.075 0 -3.9 -0.787T4.925 19.075q-1.35 -1.35 -2.137 -3.175T2 12q0 -2.075 0.788 -3.9T4.925 4.925q1.35 -1.35 3.175 -2.137T12 2q2.075 0 3.9 0.788T19.075 4.925q1.35 1.35 2.138 3.175T22 12q0 2.075 -0.787 3.9T19.075 19.075q-1.35 1.35 -3.175 2.138T12 22Zm0 -2q3.35 0 5.675 -2.325t2.325 -5.675q0 -3.35 -2.325 -5.675t-5.675 -2.325q-3.35 0 -5.675 2.325t-2.325 5.675q0 3.35 2.325 5.675t5.675 2.325Zm0 -8Z";
    static final String WARNING_ICON = "m1 21 11 -19 11 19H1Zm3.45 -2h15.1L12 6 4.45 19Zm7.55 -1q0.425 0 0.713 -0.287T13 17q0 -0.425 -0.287 -0.712T12 16q-0.425 0 -0.712 0.288T11 17q0 0.425 0.288 0.713T12 18Zm-1 -3h2v-5h-2v5Zm1 -2.5Z";
    /**
     * Icon sizes, as a fraction of the 24px drawing, so they grow with the interface zoom. Three only:
     * 14px for marks inside a line of text (chevrons, status, the copy mark in a row), 16px beside a
     * label, and 18px for a button that is only an icon.
     */
    static final double ICON_INLINE = 0.583;
    static final double ICON_DEFAULT = 0.667;
    static final double ICON_BUTTON = 0.75;
    static final String SAVE_ICON = "M21 7v12q0 0.825 -0.587 1.413T19 21H5q-0.825 0 -1.412 -0.587T3 19v-14q0 -0.825 0.588 -1.412T5 3h12l4 4Zm-2 0.85L16.15 5H5v14h14v-11.15ZM12 18q1.25 0 2.125 -0.875t0.875 -2.125q0 -1.25 -0.875 -2.125t-2.125 -0.875q-1.25 0 -2.125 0.875t-0.875 2.125q0 1.25 0.875 2.125t2.125 0.875ZM6 10h9v-4H6v4Zm-1 -2.15v11.15 -14 2.85Z";
    static final String COPY_ICON = "M9 18q-0.825 0 -1.412 -0.587T7 16v-12q0 -0.825 0.588 -1.412T9 2h9q0.825 0 1.413 0.588T20 4v12q0 0.825 -0.587 1.413T18 18H9Zm0 -2h9v-12H9v12ZM5 22q-0.825 0 -1.412 -0.587T3 20v-14h2v14h11v2H5Zm4 -6v-12 12Z";
    static final String CHECK_ICON = "m10.6 16.6 7.05 -7.05 -1.4 -1.4 -5.65 5.65 -2.85 -2.85 -1.4 1.4 4.25 4.25Zm1.4 5.4q-2.075 0 -3.9 -0.787T4.925 19.075q-1.35 -1.35 -2.137 -3.175T2 12q0 -2.075 0.788 -3.9T4.925 4.925q1.35 -1.35 3.175 -2.137T12 2q2.075 0 3.9 0.788T19.075 4.925q1.35 1.35 2.138 3.175T22 12q0 2.075 -0.787 3.9T19.075 19.075q-1.35 1.35 -3.175 2.138T12 22Zm0 -2q3.35 0 5.675 -2.325t2.325 -5.675q0 -3.35 -2.325 -5.675t-5.675 -2.325q-3.35 0 -5.675 2.325t-2.325 5.675q0 3.35 2.325 5.675t5.675 2.325Zm0 -8Z";
    /** A plain check mark: a copy button's "Copied" state. */
    static final String DONE_ICON = "M9.55 18 3.85 12.3l1.425 -1.425L9.55 15.15l9.175 -9.175L20.15 7.4 9.55 18Z";
    static final String PENDING_ICON = "m15.3 16.7 1.4 -1.4 -3.7 -3.7v-4.6h-2v5.4l4.3 4.3ZM12 22q-2.075 0 -3.9 -0.787T4.925 19.075q-1.35 -1.35 -2.137 -3.175T2 12q0 -2.075 0.788 -3.9T4.925 4.925q1.35 -1.35 3.175 -2.137T12 2q2.075 0 3.9 0.788T19.075 4.925q1.35 1.35 2.138 3.175T22 12q0 2.075 -0.787 3.9T19.075 19.075q-1.35 1.35 -3.175 2.138T12 22Zm0 -10Zm0 8q3.325 0 5.663 -2.337T20 12q0 -3.325 -2.337 -5.662T12 4q-3.325 0 -5.662 2.338T4 12q0 3.325 2.338 5.663T12 20Z";
    static final String PREVIOUS_ICON = "M14 18 8 12l6 -6 1.4 1.4 -4.6 4.6 4.6 4.6 -1.4 1.4Z";
    static final String NEXT_ICON = "M12.6 12 8 7.4l1.4 -1.4 6 6 -6 6 -1.4 -1.4 4.6 -4.6Z";
    static final String SUN_ICON = "M12 7.5a4.5 4.5 0 1 0 0 9a4.5 4.5 0 0 0 0-9ZM11 2h2v3h-2ZM11 19h2v3h-2ZM2 11h3v2H2ZM19 11h3v2h-3ZM4.2 5.6l1.4-1.4 2.1 2.1-1.4 1.4ZM19.8 5.6l-1.4-1.4-2.1 2.1 1.4 1.4ZM4.2 18.4l1.4 1.4 2.1-2.1-1.4-1.4ZM19.8 18.4l-1.4 1.4-2.1-2.1 1.4-1.4Z";
    static final String DIMMED_ICON = "M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0-20Zm0 2v16a8 8 0 0 1 0-16Z";
    static final String MOON_ICON = "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z";
    /** Christmas: a snowflake, since the top bar's frost already has its pines. */
    static final String SNOWFLAKE_ICON =
        "M13 12L13 1.5L11 1.5L11 12ZM12.64 7.04L15.46 4.21L14.19 2.94L11.36 5.76Z"
        + "M12.64 5.76L9.81 2.94L8.54 4.21L11.36 7.04ZM12.5 12.87L21.59 7.62L20.59 5.88L11.5 11.13Z"
        + "M16.62 10.07L20.48 11.1L20.95 9.37L17.08 8.33ZM17.72 9.43L18.75 5.57L17.02 5.1L15.98 8.97Z"
        + "M11.5 12.87L20.59 18.12L21.59 16.38L12.5 11.13ZM15.98 15.03L17.02 18.9L18.75 18.43L17.72 14.57Z"
        + "M17.08 15.67L20.95 14.63L20.48 12.9L16.62 13.93ZM11 12L11 22.5L13 22.5L13 12Z"
        + "M11.36 16.96L8.54 19.79L9.81 21.06L12.64 18.24ZM11.36 18.24L14.19 21.06L15.46 19.79L12.64 16.96Z"
        + "M11.5 11.13L2.41 16.38L3.41 18.12L12.5 12.87ZM7.38 13.93L3.52 12.9L3.05 14.63L6.92 15.67Z"
        + "M6.28 14.57L5.25 18.43L6.98 18.9L8.02 15.03ZM12.5 11.13L3.41 5.88L2.41 7.62L11.5 12.87Z"
        + "M8.02 8.97L6.98 5.1L5.25 5.57L6.28 9.43ZM6.92 8.33L3.05 9.37L3.52 11.1L7.38 10.07Z";
    static final String SEARCH_ICON = "M19.6 21 13.3 14.7q-0.75 0.6 -1.725 0.95t-2.075 0.35q-2.725 0 -4.612 -1.887T3 9.5q0 -2.725 1.888 -4.612T9.5 3q2.725 0 4.613 1.888T16 9.5q0 1.1 -0.35 2.075t-0.95 1.725l6.3 6.3 -1.4 1.4ZM9.5 14q1.875 0 3.188 -1.312T14 9.5q0 -1.875 -1.312 -3.187T9.5 5q-1.875 0 -3.187 1.313T5 9.5q0 1.875 1.313 3.188T9.5 14Z";
    static final String PLUS_ICON = "M11 13H5v-2h6v-6h2v6h6v2H13v6h-2v-6Z";
    static final String MINUS_ICON = "M5 13v-2h14v2H5Z";
    static final String UP_ICON = "m7.4 15.375 -1.4 -1.4 6 -6 6 6 -1.4 1.4 -4.6 -4.6 -4.6 4.6Z";
    static final String DOWN_ICON = "M12 15.375 6 9.375l1.4 -1.4 4.6 4.6 4.6 -4.6 1.4 1.4 -6 6Z";
    /** Material "playlist add check": the Validate command. */
    static final String VALIDATE_ICON = "M3 16v-2h8v2H3Zm0 -4v-2h12v2H3Zm0 -4v-2h12v2H3Zm13.35 11L12.8 15.45l1.4 -1.4 2.15 2.1 4.25 -4.25 1.4 1.45 -5.65 5.65Z";
    /** Material "swap horiz": the Convert menu. */
    static final String CONVERT_ICON = "M7 20 2 15l5 -5 1.4 1.425 -2.575 2.575h7.175v2H5.825l2.575 2.575 -1.4 1.425Zm10 -6 -1.4 -1.425 2.575 -2.575H11v-2h7.175L15.6 5.425l1.4 -1.425 5 5 -5 5Z";
    /** Material "store": the seller party. */
    static final String SELLER_ICON = "M21.025 11.05v7.95q0 0.825 -0.587 1.413T19.025 21H5.025q-0.825 0 -1.412 -0.587T3.025 19v-7.95q-0.575 -0.525 -0.887 -1.35t-0.012 -1.8l1.05 -3.4q0.2 -0.65 0.713 -1.075t1.188 -0.425h13.9q0.675 0 1.175 0.413t0.725 1.088l1.05 3.4q0.3 0.975 -0.012 1.775T21.025 11.05Zm-6.8 -1.05q0.675 0 1.025 -0.462t0.275 -1.037l-0.55 -3.5h-1.95v3.7q0 0.525 0.35 0.913t0.85 0.388Zm-4.5 0q0.575 0 0.938 -0.387T11.025 8.7v-3.7h-1.95l-0.55 3.5q-0.1 0.6 0.263 1.05t0.938 0.45Zm-4.45 0q0.45 0 0.788 -0.325t0.413 -0.825l0.55 -3.85h-1.95l-1 3.35q-0.15 0.5 0.163 1.075t1.038 0.575Zm13.5 0q0.725 0 1.05 -0.575t0.15 -1.075l-1.05 -3.35h-1.9l0.55 3.85q0.075 0.5 0.413 0.825t0.788 0.325ZM5.025 19h14v-7.05q-0.125 0.05 -0.162 0.05H18.775q-0.675 0 -1.187 -0.225T16.575 11.05q-0.45 0.45 -1.025 0.7t-1.225 0.25q-0.675 0 -1.262 -0.25T12.025 11.05q-0.425 0.45 -0.987 0.7T9.825 12q-0.725 0 -1.312 -0.25T7.475 11.05q-0.525 0.525 -1.037 0.738T5.275 12h-0.112q-0.062 0 -0.137 -0.05v7.05Zm14 0H5.025h14Z";
    /** Material "shopping cart": the buyer party. */
    static final String BUYER_ICON = "M2 21v-18h10v4h10v14H2Zm2 -2h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm4 12h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm0 -4h2v-2h-2v2Zm4 12h8v-10H12v2h2v2h-2v2h2v2h-2v2Zm4 -6v-2h2v2h-2Zm0 4v-2h2v2h-2Z";
    /** Material "description": the Invoice section of the Overview card. */
    /** A document outline with a folded corner, for the top bar's File menu. */
    static final String INVOICE_ICON = "M8 18h8v-2H8v2Zm0 -4h8v-2H8v2ZM6 22q-0.825 0 -1.412 -0.587T4 20v-16q0 -0.825 0.588 -1.412T6 2h8l6 6v12q0 0.825 -0.587 1.413T18 22H6Zm7 -13v-5H6v16h12v-11H13ZM6 4v5 -5 16 -16Z";
    /** Material "attach money": the Amounts section. */
    static final String AMOUNT_ICON = "M14 13q-1.25 0 -2.125 -0.875t-0.875 -2.125q0 -1.25 0.875 -2.125t2.125 -0.875q1.25 0 2.125 0.875t0.875 2.125q0 1.25 -0.875 2.125t-2.125 0.875ZM7 16q-0.825 0 -1.412 -0.587T5 14v-8q0 -0.825 0.588 -1.412T7 4h14q0.825 0 1.413 0.588T23 6v8q0 0.825 -0.587 1.413T21 16H7Zm2 -2h10q0 -0.825 0.588 -1.412T21 12v-4q-0.825 0 -1.412 -0.587T19 6H9q0 0.825 -0.587 1.413T7 8v4q0.825 0 1.413 0.588T9 14Zm11 6H3q-0.825 0 -1.412 -0.587T1 18v-11h2v11h17v2ZM7 14v-8 8Z";
    /** Material "code": the Format and profile section. */
    static final String FORMAT_ICON = "M8 18 2 12l6 -6 1.425 1.425 -4.6 4.6 4.575 4.575 -1.4 1.4Zm8 0 -1.425 -1.425 4.6 -4.6 -4.575 -4.575 1.4 -1.4 6 6 -6 6Z";
    static final String SHIELD_ICON = "M12 22q-3.475 -0.875 -5.737 -3.988T4 11.1v-6.1l8 -3 8 3v6.1q0 3.8 -2.262 6.913T12 22Zm0 -2.1q2.6 -0.825 4.3 -3.3t1.7 -5.5v-4.725l-6 -2.25 -6 2.25v4.725q0 3.025 1.7 5.5t4.3 3.3Zm0 -7.9Z";
    static final String CLOSE_ICON = "m6.4 19 -1.4 -1.4 5.6 -5.6 -5.6 -5.6 1.4 -1.4 5.6 5.6 5.6 -5.6 1.4 1.4 -5.6 5.6 5.6 5.6 -1.4 1.4 -5.6 -5.6 -5.6 5.6Z";
    static final String MORE_ICON = "M6 14q-0.825 0 -1.412 -0.587T4 12q0 -0.825 0.588 -1.412T6 10q0.825 0 1.413 0.588T8 12q0 0.825 -0.587 1.413T6 14Zm6 0q-0.825 0 -1.412 -0.587T10 12q0 -0.825 0.588 -1.412T12 10q0.825 0 1.413 0.588T14 12q0 0.825 -0.587 1.413T12 14Zm6 0q-0.825 0 -1.412 -0.587T16 12q0 -0.825 0.588 -1.412T18 10q0.825 0 1.413 0.588T20 12q0 0.825 -0.587 1.413T18 14Z";
    static final String MAXIMIZE_ICON = "M3 21v-8h2v4.6l12.6 -12.6H13v-2h8v8h-2v-4.6L6.4 19h4.6v2H3Z";
    static final String RESTORE_ICON = "m3.4 22 -1.4 -1.4 6.6 -6.6H4v-2h8v8h-2v-4.6L3.4 22Zm8.6 -10v-8h2v4.6l6.6 -6.6 1.4 1.4 -6.6 6.6h4.6v2H12Z";

    /** Marks a button with no outline at rest: toolbar actions that sit beside one filled primary action. */
    static final String QUIET_BUTTON = "quiet-button";

    /**
     * The interface zoom (1.0 at 100%). Text follows it through the root font
     * size; SVG icons and the few pixel sizes set in code multiply by it.
     * Changed only on the JavaFX thread.
     */
    private static final DoubleProperty INTERFACE_ZOOM = new SimpleDoubleProperty(1.0);

    private DesktopUi() {
    }

    static void setInterfaceZoom(double zoom) {
        INTERFACE_ZOOM.set(zoom);
    }

    static DoubleExpression interfaceZoom() {
        return INTERFACE_ZOOM;
    }

    /** A lookup status as read in a finished check's status message. */
    static String peppolStatusWords(PeppolStatus status) {
        return switch (status) {
            case REGISTERED -> Messages.text("registered").toLowerCase(java.util.Locale.ROOT);
            case NOT_REGISTERED -> Messages.text("not.registered").toLowerCase(java.util.Locale.ROOT);
            case LOOKUP_FAILED -> Messages.text("lookup.failed").toLowerCase(java.util.Locale.ROOT);
        };
    }

    /**
     * An indeterminate spinner that holds focus while a lookup runs. As a
     * progress bar it reports a value of 0, which Narrator reads as "0%
     * progress bar"; as text it reads only its accessible text.
     */
    static void busyIndicatorRole(ProgressIndicator indicator) {
        indicator.setAccessibleRole(AccessibleRole.TEXT);
    }

    /** Whether {@code node} is {@code ancestor} or one of its descendants. */
    static boolean isInside(Node node, Node ancestor) {
        for (Node current = node; current != null && ancestor != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** A 24px icon drawn at {@code scale} of its size at 100%, growing with the interface zoom. */
    static SVGPath zoomedIcon(String path, double scale, String styleClass) {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.scaleXProperty().bind(INTERFACE_ZOOM.multiply(scale));
        icon.scaleYProperty().bind(INTERFACE_ZOOM.multiply(scale));
        icon.getStyleClass().add(styleClass);
        return icon;
    }

    /**
     * A toolbar button drawn as an icon. {@code name} stays its text, hidden
     * by the icon, so it is still the accessible name.
     */
    static Button iconButton(String path, String name) {
        StackPane icon = zoomedSize(new StackPane(zoomedIcon(path, ICON_BUTTON, "toolbar-icon")), 18, 18);
        icon.setMouseTransparent(true);
        Button button = new Button(name, icon);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(name);
        button.getStyleClass().add("toolbar-icon-button");
        return button;
    }

    /**
     * A flat icon-only button for a bar of secondary actions. {@code name} is its accessible name
     * and its tooltip; callers with a longer explanation replace the tooltip.
     */
    static Button quietIconButton(String path, String name) {
        StackPane icon = zoomedSize(new StackPane(zoomedIcon(path, DesktopUi.ICON_DEFAULT, "quiet-icon")), 16, 16);
        icon.setMouseTransparent(true);
        Button button = new Button(name, icon);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(name);
        button.setTooltip(new javafx.scene.control.Tooltip(name));
        button.getStyleClass().add("quiet-icon-button");
        return button;
    }

    /**
     * A flat button with a 16px icon and a short word, for a bar of secondary actions beside quiet
     * icon buttons. {@code name} is its accessible name and its tooltip, and may be longer than the
     * word ("Copy" is named "Copy XML").
     */
    static Button quietTextButton(String path, String text, String name) {
        StackPane icon = zoomedSize(new StackPane(zoomedIcon(path, DesktopUi.ICON_DEFAULT, "quiet-icon")), 16, 16);
        icon.setMouseTransparent(true);
        Button button = new Button(text, icon);
        button.setContentDisplay(ContentDisplay.LEFT);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setAccessibleText(name);
        button.setTooltip(new javafx.scene.control.Tooltip(name));
        button.getStyleClass().addAll("quiet-icon-button", "quiet-text-button");
        return button;
    }

    /**
     * The canvas gap between the zones (Overview, Document, Validation drawer, Peppol lookup) and round
     * them, at 100% zoom: 8px since the sheets carry an outline (12px before), which gives a laptop screen
     * back some room.
     */
    static final double ZONE_GAP = 8;

    /**
     * Clips a card to its rounded outline, so square-cornered children do not poke past the border. JavaFX draws
     * such a card through a picture of it in every frame; a large one that scrolls uses {@link #coverCorners}.
     */
    static void roundCorners(Region region, double radius) {
        Rectangle clip = new Rectangle();
        clip.setArcWidth(radius * 2);
        clip.setArcHeight(radius * 2);
        clip.widthProperty().bind(region.widthProperty());
        clip.heightProperty().bind(region.heightProperty());
        region.setClip(clip);
    }

    /**
     * Rounds a sheet that stands on the window's ground by covering its four corners in the ground's colour, with
     * a plain rectangular clip. It looks like {@link #roundCorners} and costs nothing while the content scrolls.
     * Call it before {@link #sheetEdge}, which draws over the covers.
     */
    static void coverCorners(Pane sheet, double radius) {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(sheet.widthProperty());
        clip.heightProperty().bind(sheet.heightProperty());
        sheet.setClip(clip);
        for (int right = 0; right < 2; right++) {
            for (int bottom = 0; bottom < 2; bottom++) {
                SVGPath cover = new SVGPath();
                cover.setContent(cornerCover(radius, right == 1 ? -1 : 1, bottom == 1 ? -1 : 1));
                cover.getStyleClass().add("sheet-corner");
                // It takes the clicks on it: what lies under it cannot be seen.
                cover.setManaged(false);
                cover.setViewOrder(-1);
                if (right == 1) {
                    cover.layoutXProperty().bind(sheet.widthProperty());
                }
                if (bottom == 1) {
                    cover.layoutYProperty().bind(sheet.heightProperty());
                }
                sheet.getChildren().add(cover);
            }
        }
    }

    /** What lies between a corner at 0,0 and its arc; {@code x} and {@code y}, 1 or -1, point into the sheet. */
    private static String cornerCover(double radius, int x, int y) {
        return String.format(Locale.ROOT, "M%1$d,%2$d L%3$.1f,%2$d L%3$.1f,0 A%5$.1f,%5$.1f 0 0 %6$d 0,%4$.1f L%1$d,%4$.1f Z",
            -x, -y, x * radius, y * radius, radius, x == y ? 0 : 1);
    }

    /**
     * Draws a sheet's outline in front of its content. A region paints its own border under its children,
     * so content that fills the sheet (the PDF view, the drawer's header) would hide it; this edge is
     * an unmanaged, mouse-transparent child drawn in front of the others and sized with the sheet. It is
     * returned so that a caller that resets the sheet's children can put it back.
     */
    static Region sheetEdge(Pane sheet) {
        Region edge = new Region();
        edge.getStyleClass().add("sheet-edge");
        edge.setManaged(false);
        edge.setMouseTransparent(true);
        edge.setFocusTraversable(false);
        edge.setViewOrder(-1);
        Runnable fit = () -> edge.resizeRelocate(0, 0, sheet.getWidth(), sheet.getHeight());
        sheet.widthProperty().addListener((obs, old, now) -> fit.run());
        sheet.heightProperty().addListener((obs, old, now) -> fit.run());
        sheet.getChildren().add(edge);
        return edge;
    }

    static SVGPath statusIcon(String path, String styleClass) {
        return zoomedIcon(path, DesktopUi.ICON_INLINE, styleClass);
    }

    /**
     * Fixes a region at {@code width} x {@code height} pixels at 100%, scaled by
     * the interface zoom: scaling an icon does not change its layout bounds, so
     * the box around it carries the size.
     */
    static <R extends Region> R zoomedSize(R region, double width, double height) {
        region.minWidthProperty().bind(INTERFACE_ZOOM.multiply(width));
        region.prefWidthProperty().bind(INTERFACE_ZOOM.multiply(width));
        region.maxWidthProperty().bind(INTERFACE_ZOOM.multiply(width));
        region.minHeightProperty().bind(INTERFACE_ZOOM.multiply(height));
        region.prefHeightProperty().bind(INTERFACE_ZOOM.multiply(height));
        region.maxHeightProperty().bind(INTERFACE_ZOOM.multiply(height));
        return region;
    }

    /**
     * Makes {@code node} a Tab stop only while an assistive technology is
     * active. A screen reader then reaches read-only values and the status it
     * would otherwise never hear (JavaFX has no live regions, checked on 21), while
     * keyboard users who can see the screen are not walked through every value.
     * Focus moved by the app with {@code requestFocus} works either way.
     */
    static <N extends Node> N assistiveTabStop(N node) {
        node.focusTraversableProperty().bind(Platform.accessibilityActiveProperty());
        return node;
    }

    static TextArea selectableText(String value) {
        // One measuring node per area.
        Text measurement = new Text();
        // As the area draws its text: the default bounds are lower (54px instead of 62px for four lines of
        // Consolas), which cut the last line of a long identifier at the bottom.
        measurement.setBoundsType(TextBoundsType.LOGICAL_VERTICAL_CENTER);
        TextArea area = new TextArea(value == null ? "" : value) {
            // The height follows the width: a grid or box hands the area the width it
            // will get before it asks for the height, so a window that grows (maximize)
            // gets one-line rows at once instead of keeping the lines of the narrower
            // window (1.9.12; a height bound to the area's current width was asked
            // before the new width arrived, and the request to lay out again was lost).
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                return wrappedHeight(this, measurement, width > 0 ? width : getWidth());
            }
        };
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(1);
        area.setMinWidth(0);
        area.setMinHeight(Region.USE_PREF_SIZE);
        area.setMaxHeight(Region.USE_PREF_SIZE);
        area.setMaxWidth(Double.MAX_VALUE);
        area.getStyleClass().add("selectable-text");
        // A click still focuses the area for selection and Ctrl+C.
        assistiveTabStop(area);
        // Selecting in another value releases this one: no stale highlight stays behind.
        area.focusedProperty().addListener((obs, was, focused) -> {
            // Only when focus moved inside the window: the context menu or a switch to another
            // application keeps the selection, so Copy still has something to copy.
            if (!focused && area.getScene() != null && area.getScene().getFocusOwner() != area) {
                area.deselect();
            }
        });
        // A parent that does not pass the width (no content bias support) still hears of a
        // width that changes the number of lines, after the layout pass that set it.
        area.widthProperty().addListener((obs, was, now) -> {
            if (Math.abs(wrappedHeight(area, measurement, now.doubleValue()) - area.getHeight()) > 0.5) {
                Platform.runLater(area::requestLayout);
            }
        });
        area.textProperty().addListener((obs, was, now) -> area.requestLayout());
        area.fontProperty().addListener((obs, was, now) -> area.requestLayout());
        return area;
    }

    /** The height of {@code area}'s text wrapped at {@code width}, as the area draws it. */
    private static double wrappedHeight(TextArea area, Text measurement, double width) {
        measurement.setText(area.getText());
        measurement.setFont(area.getFont());
        // The stylesheet zeroes the area's padding and its scroll bars, so the text
        // wraps at exactly the area's own width. Measuring narrower than that (the
        // 2px of slack before 1.9.12) reserved a blank second line under a value
        // that just fits, such as "380 (Commercial invoice)" in the Overview at 125%.
        double contentWidth = width - area.snappedLeftInset() - area.snappedRightInset();
        double availableWidth = width > 1 ? Math.max(40, contentWidth) : 180;
        measurement.setWrappingWidth(availableWidth);
        return Math.max(18, Math.ceil(measurement.getLayoutBounds().getHeight()) + 2);
    }

    static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    static void copyToClipboard(String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        Clipboard.getSystemClipboard().setContent(content);
    }

    static String syntaxLabel(String syntaxId) {
        return switch (valueOrDash(syntaxId).toLowerCase(Locale.ROOT)) {
            case "cii" -> "UN/CEFACT CII";
            case "ubl" -> "OASIS UBL";
            case "cdar" -> "UN/CEFACT CDAR";
            case "ebinterface" -> "ebInterface";
            case "fatturapa" -> "FatturaPA";
            case "ksef" -> "KSeF";
            case "—" -> "—";
            default -> syntaxId;
        };
    }

    /**
     * A national format that is neither CII nor UBL.
     *
     * @param drawable whether Visualize from XML knows this version of it; those are the versions with a rule set
     */
    record NationalXml(String name, boolean drawable) {
    }

    /** The national format of the XML, or null for any other XML. */
    static NationalXml nationalXml(InvoiceSummary summary) {
        return summary != null && List.of("ebinterface", "fatturapa", "ksef").contains(summary.syntaxId())
            ? new NationalXml(summary.profileName(), !summary.vesId().isBlank()) : null;
    }

    static String amountLabel(String amount, String currency) {
        String value = valueOrDash(amount);
        return currency == null || currency.isBlank() || "—".equals(value)
            ? value
            : value + " " + currency;
    }
}

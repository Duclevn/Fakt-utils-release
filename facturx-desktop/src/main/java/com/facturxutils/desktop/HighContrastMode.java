package com.facturxutils.desktop;

import java.util.List;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.scene.Scene;
import javafx.scene.layout.Background;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;

/**
 * Hands the colours back to the platform when Windows High Contrast is on.
 *
 * <p>JavaFX has no public high-contrast API. It does switch Modena to a
 * high-contrast theme by itself (internally, through
 * {@code PlatformImpl.setAccessibilityTheme}) and that theme redefines
 * {@code -fx-base} to white or black. The application sheet is an author
 * sheet, so it would override the theme. This class avoids the unsupported
 * internals: an invisible probe node resolves {@code -fx-base} through
 * ordinary CSS, and when the result is not Modena's default light base a
 * second sheet maps every {@code .root} colour token onto the platform
 * palette.
 *
 * <p>The detection depends on Modena's documented default base and on the
 * theme redefining {@code -fx-base}; both held for JavaFX 21, the version this was written against.
 */
final class HighContrastMode {
    /** Modena's default {@code -fx-base}. */
    static final Color MODENA_DEFAULT_BASE = Color.web("#ececec");
    static final String DARK_SHEET = HighContrastMode.class.getResource("peppol-utils-dark.css").toExternalForm();
    static final String DIMMED_SHEET = HighContrastMode.class.getResource("peppol-utils-dimmed.css").toExternalForm();
    /** The Christmas appearance: the light theme with a cranberry top bar, pine accents and warm snow. */
    static final String CHRISTMAS_SHEET =
        HighContrastMode.class.getResource("peppol-utils-christmas.css").toExternalForm();
    /** Light's command colours and its slate Document card; Christmas builds on the base sheet without them. */
    static final String LIGHT_SHEET = HighContrastMode.class.getResource("peppol-utils-light.css").toExternalForm();
    static final String PLATFORM_SHEET =
        HighContrastMode.class.getResource("peppol-utils-high-contrast.css").toExternalForm();

    /** Windows High Contrast is in force: its sheet replaces the chosen appearance. */
    private static final ReadOnlyBooleanWrapper ACTIVE = new ReadOnlyBooleanWrapper(false);

    private HighContrastMode() {
    }

    /** True while Windows High Contrast is on; the theme button then names it instead of the choice. */
    static ReadOnlyBooleanProperty active() {
        return ACTIVE.getReadOnlyProperty();
    }

    /** Whether a resolved {@code -fx-base} paint comes from a high-contrast theme. */
    static boolean isHighContrastBase(Paint base) {
        return base instanceof Color color && !color.equals(MODENA_DEFAULT_BASE);
    }

    /** Re-evaluate the appearance when either the platform palette or the user's choice changes. */
    static void install(Scene scene, Pane root, ReadOnlyObjectProperty<DesktopTheme> theme) {
        Region probe = new Region();
        probe.setStyle("-fx-background-color: -fx-base;");
        probe.setManaged(false);
        probe.setMinSize(0, 0);
        probe.setPrefSize(0, 0);
        probe.setMaxSize(0, 0);
        probe.setMouseTransparent(true);
        probe.setFocusTraversable(false);
        Runnable refresh = () -> {
            Background resolved = probe.getBackground();
            if (resolved != null && !resolved.getFills().isEmpty()) {
                Paint base = resolved.getFills().getFirst().getFill();
                apply(scene.getStylesheets(), base, theme.get());
                ChristmasDecor.setActive(!isHighContrastBase(base) && theme.get() == DesktopTheme.CHRISTMAS);
                ACTIVE.set(isHighContrastBase(base));
            }
        };
        probe.backgroundProperty().addListener(obs -> refresh.run());
        theme.addListener(obs -> refresh.run());
        root.getChildren().add(probe);
    }

    static void apply(List<String> sheets, Paint base, DesktopTheme theme) {
        String active = isHighContrastBase(base) ? PLATFORM_SHEET : switch (theme) {
            case LIGHT -> LIGHT_SHEET;
            case DARK -> DARK_SHEET;
            case DIMMED -> DIMMED_SHEET;
            case CHRISTMAS -> CHRISTMAS_SHEET;
        };
        sheets.removeIf(sheet -> (sheet.equals(DARK_SHEET) || sheet.equals(DIMMED_SHEET)
            || sheet.equals(PLATFORM_SHEET) || sheet.equals(CHRISTMAS_SHEET) || sheet.equals(LIGHT_SHEET))
            && !sheet.equals(active));
        if (!sheets.contains(active)) {
            sheets.add(active);
        }
    }
}

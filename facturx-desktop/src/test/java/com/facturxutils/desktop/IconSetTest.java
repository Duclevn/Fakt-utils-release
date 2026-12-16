package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Bounds;
import javafx.scene.shape.SVGPath;
import org.junit.jupiter.api.Test;

/** The icons are one family drawn on a 24px grid: a path that drifts off it shows as a broken glyph. */
class IconSetTest {
    private static List<Field> icons() {
        List<Field> icons = new ArrayList<>();
        for (Field field : DesktopUi.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getName().endsWith("_ICON")
                && field.getType() == String.class) {
                icons.add(field);
            }
        }
        return icons;
    }

    @Test
    void everyIconFillsItsGridWithoutLeavingIt() throws IllegalAccessException {
        List<Field> icons = icons();
        assertFalse(icons.isEmpty());
        for (Field field : icons) {
            field.setAccessible(true);
            SVGPath path = new SVGPath();
            path.setContent((String) field.get(null));
            Bounds bounds = path.getBoundsInLocal();
            String name = field.getName();
            assertTrue(bounds.getMinX() >= 0 && bounds.getMinY() >= 0
                && bounds.getMaxX() <= 24.01 && bounds.getMaxY() <= 24.01, name + " leaves the 24px grid: " + bounds);
            assertTrue(Math.max(bounds.getWidth(), bounds.getHeight()) >= 12, name + " is too small: " + bounds);
        }
    }

    @Test
    void thereAreThreeIconSizesInIncreasingOrder() {
        assertTrue(DesktopUi.ICON_INLINE < DesktopUi.ICON_DEFAULT && DesktopUi.ICON_DEFAULT < DesktopUi.ICON_BUTTON);
        assertEquals(14.0, Math.round(DesktopUi.ICON_INLINE * 24), 0.5);
        assertEquals(16.0, Math.round(DesktopUi.ICON_DEFAULT * 24), 0.5);
        assertEquals(18.0, Math.round(DesktopUi.ICON_BUTTON * 24), 0.5);
    }
}

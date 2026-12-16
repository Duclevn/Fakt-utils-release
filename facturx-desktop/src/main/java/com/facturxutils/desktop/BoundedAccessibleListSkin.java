package com.facturxutils.desktop;

import javafx.scene.AccessibleAttribute;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Skin;
import javafx.scene.control.skin.ListViewSkin;

/**
 * A list skin whose accessibility tree stops at the rows on screen once the list is long.
 * JavaFX describes a row to UI Automation by building a cell for it, and a client that walks the
 * whole tree (Inspect, an automation tool, a screen reader's item navigation) has the list build
 * one cell per row before the next layout drops them: a report of seventeen thousand findings
 * built seventeen thousand cells, gigabytes, and the native window ran out of memory. A long list
 * therefore offers only its visible rows; the others are reached as the keyboard scrolls them into
 * view, and the item count still tells the whole length.
 */
final class BoundedAccessibleListSkin<T> extends ListViewSkin<T> {
    /** Up to this many rows, every row is in the tree, as JavaFX does by default. */
    static final int FULL_TREE_LIMIT = 200;

    BoundedAccessibleListSkin(ListView<T> list) {
        super(list);
    }

    /** A list view that uses this skin. */
    static <T> ListView<T> listView() {
        return new ListView<>() {
            @Override
            protected Skin<?> createDefaultSkin() {
                return new BoundedAccessibleListSkin<>(this);
            }
        };
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
        if (attribute == AccessibleAttribute.ITEM_AT_INDEX
            && getSkinnable().getItems().size() > FULL_TREE_LIMIT) {
            if (parameters.length == 0 || !(parameters[0] instanceof Integer index)) {
                return null;
            }
            IndexedCell<T> cell = getVirtualFlow().getVisibleCell(index);
            return cell != null && cell.isVisible() && cell.getIndex() == index ? cell : null;
        }
        return super.queryAccessibleAttribute(attribute, parameters);
    }
}

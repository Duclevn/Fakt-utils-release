package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ListView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BoundedAccessibleListSkinTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private record Probe(int count, boolean firstShown, boolean farShown, long cellsAfterWalk, long cellsBefore) {
    }

    private static Probe walk(int items) throws Exception {
        CompletableFuture<Probe> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ListView<String> list = BoundedAccessibleListSkin.listView();
                list.getItems().setAll(IntStream.range(0, items).mapToObj(i -> "Finding " + i).toList());
                new Scene(list, 300, 200);
                list.applyCss();
                list.layout();
                long before = cells(list);
                // What a UI Automation client walking every row asks for.
                for (int index = 0; index < items; index++) {
                    list.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, index);
                }
                result.complete(new Probe(
                    (Integer) list.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT),
                    list.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 0) != null,
                    list.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, items - 1) != null,
                    cells(list), before));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }

    private static long cells(Node root) {
        return root.lookupAll(".list-cell").stream().filter(IndexedCell.class::isInstance).count();
    }

    @Test
    void aLongListOffersOnlyItsVisibleRowsAndBuildsNoCellForTheOthers() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        Probe probe = walk(20_000);

        assertEquals(20_000, probe.count());
        assertEquals(true, probe.firstShown());
        assertEquals(false, probe.farShown());
        assertEquals(probe.cellsBefore(), probe.cellsAfterWalk());
    }

    @Test
    void aShortListKeepsEveryRowInTheTree() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        Probe probe = walk(BoundedAccessibleListSkin.FULL_TREE_LIMIT);

        assertEquals(BoundedAccessibleListSkin.FULL_TREE_LIMIT, probe.count());
        assertEquals(true, probe.firstShown());
        assertEquals(true, probe.farShown());
    }
}

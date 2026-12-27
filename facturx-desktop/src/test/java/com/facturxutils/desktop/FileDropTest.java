package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.javafx.tk.TKClipboard;
import com.sun.javafx.tk.TKDropTargetListener;
import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.input.DataFormat;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FileDropTest {
    private static final File PDF = new File("folder", "Invoice {1}.PDF");
    private static final File XML = new File("folder", "invoice.xml");
    private static final File OTHER = new File("folder", "invoice.docx");

    private final AtomicBoolean available = new AtomicBoolean(true);
    private final List<Path> opened = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        FxToolkit.require();
    }

    @Test
    void takesExactlyOnePdfOrXml() {
        assertEquals(PDF.toPath(), FileDrop.invoice(List.of(PDF)));
        assertEquals(XML.toPath(), FileDrop.invoice(List.of(XML)));
        assertNull(FileDrop.invoice(List.of(OTHER)));
        assertNull(FileDrop.invoice(List.of(PDF, XML)));
        assertNull(FileDrop.invoice(List.of()));
    }

    @Test
    void theVeilSaysWhatADropDoesAndEndsWithIt() throws Exception {
        FileDrop drop = onFx(() -> new FileDrop(available::get, opened::add));
        onFx(() -> {
            assertFalse(drop.veil().isVisible());
            assertTrue(drop.over(List.of(PDF)));
            assertTrue(drop.veil().isVisible());
            assertEquals(Messages.text("drop.to.open", "Invoice {1}.PDF"), drop.message());
            assertFalse(drop.over(List.of(PDF, XML)));
            assertTrue(drop.veil().isVisible());
            assertEquals(Messages.text("drop.one.invoice"), drop.message());
            assertFalse(drop.drop(List.of(PDF, XML)));
            assertFalse(drop.veil().isVisible());
            drop.over(List.of(XML));
            assertTrue(drop.drop(List.of(XML)));
            assertFalse(drop.veil().isVisible());
            assertTrue(opened.isEmpty(), "The file opens after the drag has ended");
            return null;
        });
        onFx(() -> null);
        assertEquals(List.of(XML.toPath()), opened);
    }

    @Test
    void textOrABusyWindowTakesNothing() throws Exception {
        FileDrop drop = onFx(() -> new FileDrop(available::get, opened::add));
        onFx(() -> {
            assertFalse(drop.over(null));
            assertFalse(drop.over(List.of()));
            drop.over(List.of(XML));
            available.set(false);
            assertFalse(drop.over(List.of(XML)));
            assertFalse(drop.veil().isVisible());
            assertFalse(drop.drop(List.of(XML)));
            assertFalse(drop.drop(null));
            return null;
        });
        onFx(() -> null);
        assertTrue(opened.isEmpty());
    }

    /** JavaFX's own drop listener for the scene, called as the window system calls it, over a control. */
    @Test
    void aDragThroughTheSceneShowsAndHidesTheVeilAndOpensTheFile() throws Exception {
        FileDrop drop = onFx(() -> new FileDrop(available::get, opened::add));
        onFx(() -> {
            StackPane root = new StackPane(new TextArea("covers the window"));
            Scene scene = new Scene(root, 600, 400);
            scene.getStylesheets().add(FileDropTest.class.getResource("peppol-utils.css").toExternalForm());
            drop.install(scene, root);
            root.applyCss();
            root.layout();
            var type = Class.forName("javafx.scene.Scene$DropTargetListener").getDeclaredConstructor(Scene.class);
            type.setAccessible(true);
            TKDropTargetListener window = (TKDropTargetListener) type.newInstance(scene);

            assertEquals(TransferMode.COPY, window.dragEnter(300, 200, 300, 200, TransferMode.COPY, clipboard(PDF)));
            assertEquals(TransferMode.COPY, window.dragOver(310, 210, 310, 210, TransferMode.COPY));
            assertTrue(drop.veil().isVisible());
            window.dragExit(0, 0, 0, 0);
            assertFalse(drop.veil().isVisible(), "The veil goes when the drag leaves the window");

            assertNull(window.dragEnter(300, 200, 300, 200, TransferMode.COPY, clipboard(PDF, XML)));
            assertTrue(drop.veil().isVisible());
            root.applyCss();
            assertEquals(0.35, drop.veil().lookup(".drop-sheet").getOpacity(), 0.001, "A drop that opens nothing fades the sheet");
            window.dragExit(0, 0, 0, 0);

            window.dragEnter(300, 200, 300, 200, TransferMode.COPY, clipboard(PDF));
            assertEquals(TransferMode.COPY, window.drop(300, 200, 300, 200, TransferMode.COPY));
            assertFalse(drop.veil().isVisible());
            return null;
        });
        onFx(() -> null);
        assertEquals(List.of(PDF.toPath()), opened);
    }

    /** What the window system offers for files dragged from the file manager. */
    private static TKClipboard clipboard(File... files) {
        return (TKClipboard) Proxy.newProxyInstance(FileDropTest.class.getClassLoader(), new Class<?>[] {TKClipboard.class},
            (proxy, method, arguments) -> switch (method.getName()) {
                case "getContentTypes" -> Set.of(DataFormat.FILES);
                case "hasContent" -> arguments[0] == DataFormat.FILES;
                case "getContent" -> arguments[0] == DataFormat.FILES ? List.of(files) : null;
                case "getTransferModes" -> EnumSet.of(TransferMode.COPY, TransferMode.LINK);
                case "getDragViewOffsetX", "getDragViewOffsetY" -> 0.0;
                case "putContent" -> false;
                default -> null;
            });
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}

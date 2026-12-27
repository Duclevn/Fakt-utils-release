package com.facturxutils.desktop;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * Opens an invoice file that is dropped anywhere in the window. While files are dragged over it, a light veil says
 * what dropping them does: the name of the file that would open, or that only one PDF or XML file can.
 */
final class FileDrop {
    private static final String SHEET = "M6 2H13.5V7Q13.5 8.5 15 8.5H20V20Q20 22 18 22H6Q4 22 4 20V4Q4 2 6 2Z";
    private static final String SHEET_FOLD = "M14.5 2.2 19.8 7.5H15.5Q14.5 7.5 14.5 6.5Z";

    /** The type of the file, on the sheet. */
    private final Label type = new Label();
    private final StackPane sheet = DesktopUi.zoomedSize(new StackPane(sheetPart(SHEET, "drop-sheet"),
        sheetPart(SHEET_FOLD, "drop-sheet-fold"), type), 58, 72);
    private final Label message = new Label();
    private final StackPane veil = new StackPane(message);
    private final BooleanSupplier available;
    private final Consumer<Path> open;

    /** {@code available} says whether a file may be opened now; {@code open} runs after the drag has ended. */
    FileDrop(BooleanSupplier available, Consumer<Path> open) {
        this.available = available;
        this.open = open;
        message.getStyleClass().add("drop-message");
        message.setGraphic(sheet);
        type.getStyleClass().add("drop-type");
        type.translateYProperty().bind(DesktopUi.interfaceZoom().multiply(12));
        message.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        message.setMinWidth(0);
        veil.getStyleClass().add("drop-veil");
        veil.setAlignment(Pos.CENTER);
        veil.setMouseTransparent(true);
        veil.setManaged(false);
        veil.setVisible(false);
    }

    /** Covers {@code root} while files are over {@code scene}. The filters come before any control under the pointer. */
    void install(Scene scene, StackPane root) {
        root.getChildren().add(veil);
        scene.addEventFilter(DragEvent.DRAG_OVER, event -> {
            if (over(event.getDragboard().getFiles())) {
                // Never a move: the file stays where it is.
                event.acceptTransferModes(TransferMode.COPY, TransferMode.LINK);
            }
            event.consume();
        });
        scene.addEventFilter(DragEvent.DRAG_DROPPED, event -> {
            event.setDropCompleted(drop(event.getDragboard().getFiles()));
            event.consume();
        });
        scene.setOnDragExited(event -> hide());
    }

    /** Shows what dropping {@code files} does and returns whether it opens one. */
    boolean over(List<File> files) {
        if (files == null || files.isEmpty() || !available.getAsBoolean()) {
            hide();
            return false;
        }
        Path invoice = invoice(files);
        message.setText(invoice == null ? Messages.text("drop.one.invoice")
            : Messages.text("drop.to.open", invoice.getFileName()));
        type.setText(invoice == null ? "" : fileType(invoice));
        sheet.getStyleClass().remove("drop-refused");
        if (invoice == null) {
            sheet.getStyleClass().add("drop-refused");
        }
        if (!veil.isVisible()) {
            veil.setManaged(true);
            veil.setVisible(true);
            Motion.enter(veil, 0, 0);
            // The sheet falls the last few pixels, as the file would.
            Motion.enter(sheet, 0, -12);
        }
        return invoice != null;
    }

    /** Opens the dropped file once the drag has ended: a question asked during it would freeze the file manager. */
    boolean drop(List<File> files) {
        hide();
        Path invoice = files == null || !available.getAsBoolean() ? null : invoice(files);
        if (invoice == null) {
            return false;
        }
        Platform.runLater(() -> open.accept(invoice));
        return true;
    }

    private void hide() {
        Motion.finish(veil);
        Motion.finish(sheet);
        veil.setVisible(false);
        veil.setManaged(false);
    }

    /** A part of the 24-unit sheet, three times its size, kept in its place relative to the sheet's middle. */
    private static SVGPath sheetPart(String path, String styleClass) {
        SVGPath part = DesktopUi.zoomedIcon(path, 3, styleClass);
        var bounds = part.getLayoutBounds();
        part.translateXProperty().bind(DesktopUi.interfaceZoom().multiply(3 * (bounds.getCenterX() - 12)));
        part.translateYProperty().bind(DesktopUi.interfaceZoom().multiply(3 * (bounds.getCenterY() - 12)));
        return part;
    }

    private static String fileType(Path invoice) {
        String name = invoice.getFileName().toString();
        return name.substring(name.length() - 3).toUpperCase(Locale.ROOT);
    }

    StackPane veil() {
        return veil;
    }

    String message() {
        return message.getText();
    }

    /** The only file, when its name says PDF or XML; else null. Opening it reports a file that is neither. */
    static Path invoice(List<File> files) {
        if (files.size() != 1) {
            return null;
        }
        String name = files.getFirst().getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".pdf") || name.endsWith(".xml") ? files.getFirst().toPath() : null;
    }
}

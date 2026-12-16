package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A read-only value is as tall as its text: no line is cut at the bottom. */
class SelectableTextHeightTest {
    private static final String IDENTIFIER = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2::CreditNote##"
        + "urn:www.cenbii.eu:transaction:biicoretrdm014:ver1.0:#urn:www.cenbii.eu:profile:biixx:ver1.0#"
        + "urn:www.difi.no:ehf:kreditnota:ver1::2.0";
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    @Test
    void everyLineOfALongIdentifierFits() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        FutureTask<String> task = new FutureTask<>(() -> {
            StringBuilder cut = new StringBuilder();
            for (String mono : new String[] {"", "code-lists-mono"}) {
                for (int width : new int[] {240, 420, 473, 700}) {
                    TextArea area = DesktopUi.selectableText(IDENTIFIER);
                    area.getStyleClass().add(mono);
                    VBox root = new VBox(area);
                    Scene scene = new Scene(root, width, 600);
                    scene.getStylesheets().add(
                        FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
                    for (int pass = 0; pass < 3; pass++) {
                        root.applyCss();
                        root.layout();
                    }
                    double drawn = area.lookupAll(".text").stream()
                        .filter(node -> node instanceof Text text && IDENTIFIER.equals(text.getText()))
                        .mapToDouble(node -> node.getLayoutBounds().getHeight()).max().orElseThrow();
                    if (area.getHeight() < drawn) {
                        cut.append(mono).append(' ').append(width).append("px: ").append(area.getHeight())
                            .append(" for ").append(drawn).append("; ");
                    }
                }
            }
            return cut.toString();
        });
        Platform.runLater(task);
        String cut = task.get(60, TimeUnit.SECONDS);
        assertTrue(cut.isEmpty(), cut);
    }
}

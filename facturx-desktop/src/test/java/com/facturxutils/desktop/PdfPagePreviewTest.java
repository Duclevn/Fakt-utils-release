package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.time.Duration;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.junit.jupiter.api.Test;

class PdfPagePreviewTest {

    @Test
    void zoomUsesDevicePixelsBeyondTheViewportAndKeepsTheRasterBudget() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            pdf.addPage(new PDPage(PDRectangle.LETTER));
            for (double scale : new double[] {1, 1.25, 1.5, 2}) {
                var target = new PdfPagePreview.PdfRenderTarget(670, scale);
                var page = PdfPagePreview.render(pdf, 0, 2, target);
                assertEquals(Math.min(1340 * scale, Math.sqrt(4_000_000 * 612.0 / 792)), page.pixelWidth(),
                    2);
                assertTrue(page.pixels().length <= PdfPagePreview.MAX_RENDER_PIXELS);
            }
        }
    }

    @Test
    void magnifiedInsetMatchesTheSameAreaOfTheFullPageAtEveryRotation() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            var sheet = new PDPage(new PDRectangle(240, 300));
            pdf.addPage(sheet);
            try (var content = new PDPageContentStream(pdf, sheet)) {
                content.setNonStrokingColor(java.awt.Color.RED);
                content.addRect(60, 50, 110, 170);
                content.fill();
            }
            for (int rotation : new int[] {0, 90, 180, 270}) {
                sheet.setRotation(rotation);
                var whole = PdfPagePreview.render(pdf, 0, 1.5, new PdfPagePreview.PdfRenderTarget(500, 1));
                var part = new PdfPagePreview.Detail(67, 115, 365, 342);
                var detail = PdfPagePreview.render(pdf, 0, 1.5, new PdfPagePreview.PdfRenderTarget(500, 1, part));
                assertEquals(part.width(), detail.pixelWidth());
                assertEquals(part.height(), detail.pixelHeight());
                for (int y = 0; y < part.height(); y++) {
                    for (int x = 0; x < part.width(); x++) {
                        assertEquals(whole.pixels()[(part.y() + y) * whole.pixelWidth() + part.x() + x],
                            detail.pixels()[y * part.width() + x]);
                    }
                }
            }
        }
        assertFalse(new PdfPagePreview.Detail(0, 0, Integer.MAX_VALUE, 4000).fits());
    }

    @Test
    void croppedOrBlendedPagesKeepTheirWholePageRendering() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            var sheet = new PDPage(PDRectangle.LETTER);
            pdf.addPage(sheet);
            var target = new PdfPagePreview.PdfRenderTarget(670, 2, new PdfPagePreview.Detail(0, 0, 100, 100));
            sheet.setCropBox(new PDRectangle(300, 400));
            assertNull(PdfPagePreview.render(pdf, 0, 2, target));
            sheet.setCropBox(sheet.getMediaBox());
            var blend = new PDExtendedGraphicsState();
            blend.setBlendMode(BlendMode.MULTIPLY);
            sheet.setResources(new PDResources());
            sheet.getResources().add(blend);
            assertNull(PdfPagePreview.render(pdf, 0, 2, target));
            var whole = PdfPagePreview.render(pdf, 0, 2, new PdfPagePreview.PdfRenderTarget(670, 2));
            assertTrue(whole.pixels().length <= PdfPagePreview.MAX_RENDER_PIXELS);
        }
    }

    @Test
    void pagesAreDrawnWithBilinearInterpolation() {
        // Bicubic makes PDFBox shrink small-drawn images through Image.getScaledInstance, which
        // starts the AWT toolkit; in the native executable that start never returns.
        RenderingHints hints = PdfPagePreview.renderingHints();
        assertEquals(RenderingHints.VALUE_INTERPOLATION_BILINEAR, hints.get(RenderingHints.KEY_INTERPOLATION));
        assertEquals(RenderingHints.VALUE_RENDER_QUALITY, hints.get(RenderingHints.KEY_RENDERING));
        assertEquals(RenderingHints.VALUE_ANTIALIAS_ON, hints.get(RenderingHints.KEY_ANTIALIASING));
    }

    @Test
    void rendersAPageWithALargeImageDrawnSmall() throws Exception {
        try (PDDocument pdf = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);
            // Like the payment QR code of a visualized invoice: 392 pixels drawn 60 points wide.
            BufferedImage qr = new BufferedImage(392, 392, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 392; y++) {
                for (int x = 0; x < 392; x++) {
                    qr.setRGB(x, y, ((x / 14 + y / 14) % 2 == 0) ? 0x000000 : 0xFFFFFF);
                }
            }
            PDImageXObject image = LosslessFactory.createFromImage(pdf, qr);
            try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                content.drawImage(image, 400, 80, 60, 60);
            }
            PdfPagePreview.RenderedPdfPage rendered = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> PdfPagePreview.render(pdf, 0, 1.0, new PdfPagePreview.PdfRenderTarget(800, 1.0)));
            assertEquals(1, rendered.pageCount());
            assertEquals(rendered.pixelWidth() * rendered.pixelHeight(), rendered.pixels().length);
        }
    }
}

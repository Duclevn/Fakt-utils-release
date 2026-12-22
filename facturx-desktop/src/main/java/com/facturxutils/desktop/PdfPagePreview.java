package com.facturxutils.desktop;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.IntBuffer;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.RenderDestination;

/**
 * Viewport-sized PDF page rendering shared by the PDF preview and the XML
 * visualization screens. Rendering runs off the JavaFX thread; display and
 * scroll-pane construction must run on it.
 */
final class PdfPagePreview {
    private static final double PDF_LOGICAL_DPI = 96.0;
    private static final double PDF_MIN_RENDER_DPI = 72.0;
    private static final double PDF_MAX_RENDER_DPI = 240.0;
    /** About 16 MB of ARGB pixels; enough for an A4 page at 200 DPI. */
    static final long MAX_RENDER_PIXELS = 4_000_000L;

    record RenderedPdfPage(
        int[] pixels,
        int pixelWidth,
        int pixelHeight,
        int pageIndex,
        int pageCount,
        double zoom
    ) {
    }

    /** A stationary viewport on a magnified page, in device pixels relative to the sheet. */
    record Detail(int x, int y, int width, int height) {
        boolean fits() {
            return x >= 0 && y >= 0 && width > 0 && height > 0 && (long) width * height <= MAX_RENDER_PIXELS;
        }
    }

    record PdfRenderTarget(double viewportWidth, double outputScale, Detail detail) {
        PdfRenderTarget(double viewportWidth, double outputScale) {
            this(viewportWidth, outputScale, null);
        }
    }

    private PdfPagePreview() {
    }

    static PdfRenderTarget renderTarget(ScrollPane scroll, Stage stage, double fallbackSceneWidth) {
        double viewportWidth = scroll == null
            ? 0.0
            : scroll.getViewportBounds().getWidth() - PdfPageStack.HORIZONTAL_PADDING;
        if (viewportWidth < 320.0) {
            double sceneWidth = stage == null || stage.getScene() == null
                ? fallbackSceneWidth
                : stage.getScene().getWidth();
            viewportWidth = Math.max(320.0, sceneWidth * 0.7 - PdfPageStack.HORIZONTAL_PADDING);
        }
        return new PdfRenderTarget(viewportWidth, outputScale(stage));
    }

    /**
     * The window's own output scale: that of the display Windows draws it on, which changes when the window moves
     * to a display of another scale. The first screen its rectangle touches need not be that display.
     */
    private static double outputScale(Stage stage) {
        if (stage == null || stage.getScene() == null) {
            return 1.0;
        }
        double scale = Math.max(stage.getOutputScaleX(), stage.getOutputScaleY());
        return scale > 0 && Double.isFinite(scale) ? scale : 1.0;
    }

    static RenderedPdfPage render(
        PDDocument pdf,
        int pageIndex,
        double pageZoom,
        PdfRenderTarget renderTarget
    ) throws Exception {
        PDFRenderer renderer = new PDFRenderer(pdf);
        renderer.setRenderingHints(renderingHints());
        // The output raster is capped, but an embedded image is decoded at its own size first: a
        // scan of 10,000 x 14,000 pixels needs over 500 MB. Subsampling decodes it at about the
        // resolution of the preview instead.
        renderer.setSubsamplingAllowed(true);
        double[] pageSize = pageSizePoints(pdf.getPage(pageIndex));
        double pageWidth = pageSize[0];
        double pageHeight = pageSize[1];
        if (renderTarget.detail() != null) {
            PDPage page = pdf.getPage(pageIndex);
            var crop = page.getCropBox();
            var media = page.getMediaBox();
            // Preserve the existing whole-image treatment when the crop changes the sheet's aspect.
            if (crop.getWidth() != media.getWidth() || crop.getHeight() != media.getHeight()
                || needsTransparentBackground(page)) {
                return null;
            }
            double width = displayWidth(pageWidth, renderTarget.viewportWidth(), pageZoom);
            double scale = width * renderTarget.outputScale() / pageWidth;
            Detail part = renderTarget.detail();
            if (!part.fits() || !Double.isFinite(scale) || scale <= 0
                || pageWidth * pageHeight * scale * scale > PdfPageStack.PREFETCH_PIXEL_BUDGET) {
                return null;
            }
            // Same hints, page rotation and optional content as renderImageWithDPI. Only the visible
            // pixels get a backing store. Never change the document's boxes or its contents.
            BufferedImage detail = new BufferedImage(part.width(), part.height(), BufferedImage.TYPE_INT_RGB);
            var graphics = detail.createGraphics();
            try {
                graphics.setBackground(Color.WHITE);
                graphics.clearRect(0, 0, part.width(), part.height());
                graphics.translate(-part.x(), -part.y());
                renderer.renderPageToGraphics(pageIndex, graphics, (float) scale, (float) scale, RenderDestination.EXPORT);
            } finally {
                graphics.dispose();
            }
            return pixels(detail, pageIndex, pdf.getNumberOfPages(), pageZoom);
        }
        double renderDpi = renderDpi(pageWidth, pageHeight, pageZoom, renderTarget);
        // RGB: PDFBox paints the page on white paper. An ARGB render leaves every area the PDF
        // does not fill transparent, so the grey backdrop showed through the page.
        BufferedImage image = renderer.renderImageWithDPI(pageIndex, (float) renderDpi, ImageType.RGB);
        return pixels(image, pageIndex, pdf.getNumberOfPages(), pageZoom);
    }

    // PDFBox composites pages with non-normal blend modes on a transparent canvas before
    // adding the paper colour. For those pages keep its whole-page rendering (PDFBOX-4095).
    private static boolean needsTransparentBackground(PDPage page) {
        var resources = page.getResources();
        if (resources != null) {
            for (var name : resources.getExtGStateNames()) {
                var state = resources.getExtGState(name);
                if (state != null && state.getBlendMode() != BlendMode.NORMAL) {
                    return true;
                }
            }
        }
        return false;
    }

    private static RenderedPdfPage pixels(BufferedImage image, int pageIndex, int count, double pageZoom) {
        int[] pixels;
        if (image.getRaster().getDataBuffer() instanceof DataBufferInt dataBuffer
            && dataBuffer.getOffset() == 0
            && dataBuffer.getData().length >= image.getWidth() * image.getHeight()) {
            pixels = dataBuffer.getData();
            // TYPE_INT_RGB leaves the alpha byte at zero; the page is opaque.
            for (int index = 0; index < pixels.length; index++) {
                pixels[index] |= 0xFF000000;
            }
        } else {
            pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
            for (int index = 0; index < pixels.length; index++) {
                pixels[index] = premultiplyArgb(pixels[index]);
            }
        }
        return new RenderedPdfPage(
            pixels,
            image.getWidth(),
            image.getHeight(),
            pageIndex,
            count,
            pageZoom);
    }

    static double displayWidth(double points, double available, double zoom) {
        return Math.max(1, Math.min(points * PDF_LOGICAL_DPI / 72.0, available) * zoom);
    }

    private static double renderDpi(double pageWidth, double pageHeight, double pageZoom, PdfRenderTarget renderTarget) {
        // Zoom applies to the fitted sheet. At high zoom part of it scrolls out of view.
        double displayedWidth = displayWidth(pageWidth, renderTarget.viewportWidth(), pageZoom);
        // One image pixel per device pixel of the displayed page.
        double requestedDpi = displayedWidth * renderTarget.outputScale()
            * 72.0 / Math.max(1.0, pageWidth);
        return cappedRenderDpi(pageWidth, pageHeight, clamp(requestedDpi,
            PDF_MIN_RENDER_DPI,
            PDF_MAX_RENDER_DPI));
    }

    /** The width in pixels {@link #render} draws a page of this size in points for; a cropped page comes out smaller. */
    static double renderedWidth(double pageWidth, double pageHeight, double pageZoom, PdfRenderTarget renderTarget) {
        return pageWidth * renderDpi(pageWidth, pageHeight, pageZoom, renderTarget) / 72.0;
    }

    /**
     * The hints the pages are drawn with. PDFBox's default asks for bicubic interpolation, and
     * with it PDFBox shrinks an image drawn at under half its size (a payment QR code, say)
     * through {@code Image.getScaledInstance}, which starts the AWT toolkit. In the native
     * executable that start never returns, so the page never finished rendering and the window
     * stayed on "Visualizing invoice..." for good. Bilinear interpolation keeps PDFBox on
     * {@code Graphics2D} and draws the same page.
     */
    static RenderingHints renderingHints() {
        RenderingHints hints = new RenderingHints(null);
        hints.put(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        hints.put(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        hints.put(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return hints;
    }

    /**
     * The DPI to render at: the requested one, reduced until the raster fits the pixel budget. A
     * page so large that this takes the DPI below 1 is rendered at that lower DPI instead of at a
     * floor that would exceed the budget.
     */
    static double cappedRenderDpi(double pageWidthPoints, double pageHeightPoints,
        double requestedDpi) {
        double width = Math.max(1.0, pageWidthPoints);
        double height = Math.max(1.0, pageHeightPoints);
        double dpi = Math.min(requestedDpi, Math.sqrt(MAX_RENDER_PIXELS * 72.0 * 72.0 / (width * height)));
        if (renderedPixels(width, height, dpi) <= MAX_RENDER_PIXELS) {
            return dpi;
        }
        // Rounding up both edges can push a fitted sheet over the limit. Find the closest
        // safe scale, also for long narrow sheets where one edge rounds up to a single pixel.
        double low = 0;
        double high = Math.min(dpi, MAX_RENDER_PIXELS * 72.0 / Math.max(width, height));
        for (int step = 0; step < 20; step++) {
            double mid = (low + high) / 2;
            if (renderedPixels(width, height, mid) <= MAX_RENDER_PIXELS) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private static double renderedPixels(double widthPoints, double heightPoints, double dpi) {
        double scale = dpi / 72.0;
        return Math.max(1.0, Math.ceil(widthPoints * scale)) * Math.max(1.0, Math.ceil(heightPoints * scale));
    }

    /** The page label: "Page 3 / 12   100%", the page counted from one. */
    static String pageLabelText(int pageIndex, int pageCount, double zoom) {
        return pageText(pageIndex, pageCount) + "   " + zoomText(zoom);
    }

    /** "Page 4 / 12", the Document card's page label; the zoom has its own label. */
    static String pageText(int pageIndex, int pageCount) {
        return Messages.text("page.position", Messages.text("page"), pageIndex + 1, pageCount);
    }

    /** "100%". */
    static String zoomText(double zoom) {
        return Math.round(zoom * 100) + "%";
    }
    /** The rendered raster as an image; the pixel array stays the image's backing store. */
    static WritableImage toImage(RenderedPdfPage page) {
        PixelBuffer<IntBuffer> pixelBuffer = new PixelBuffer<>(
            page.pixelWidth(),
            page.pixelHeight(),
            IntBuffer.wrap(page.pixels()),
            PixelFormat.getIntArgbPreInstance());
        return new WritableImage(pixelBuffer);
    }

    /** The page's width and height in points as it is displayed: a page rotated a quarter turn swaps them. */
    static double[] pageSizePoints(PDPage page) {
        var mediaBox = page.getMediaBox();
        int rotation = Math.floorMod(page.getRotation(), 360);
        boolean turned = rotation == 90 || rotation == 270;
        return turned
            ? new double[] {mediaBox.getHeight(), mediaBox.getWidth()}
            : new double[] {mediaBox.getWidth(), mediaBox.getHeight()};
    }

    static int premultiplyArgb(int argb) {
        int alpha = argb >>> 24;
        if (alpha == 0 || alpha == 255) {
            return alpha == 0 ? 0 : argb;
        }
        int red = ((argb >>> 16) & 0xff) * alpha / 255;
        int green = ((argb >>> 8) & 0xff) * alpha / 255;
        int blue = (argb & 0xff) * alpha / 255;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}

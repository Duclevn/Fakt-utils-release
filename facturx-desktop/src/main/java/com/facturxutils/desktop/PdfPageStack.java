package com.facturxutils.desktop;

import com.facturxutils.desktop.PdfPagePreview.Detail;
import com.facturxutils.desktop.PdfPagePreview.PdfRenderTarget;
import com.facturxutils.desktop.PdfPagePreview.RenderedPdfPage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Every page of a PDF in one scrolling column, rendered lazily. Each page has a sized, white
 * placeholder from the start, so the scroll bar and the page positions are right for the whole
 * document; only the pages in view, plus one before and one after while they fit a pixel budget,
 * hold a rendered image, and the others give theirs back as they scroll away. The page the view
 * is on follows the scroll position. Rendering runs on the supplied executor; everything else,
 * and every callback, runs on the JavaFX thread. A render that has not started when its page
 * leaves the window is cancelled, so a fast scroll through a long document does not render
 * every page it passed.
 */
final class PdfPageStack {
    /** The column's padding, set in code (a CSS padding would override the balancing left padding). */
    static final double PADDING = 20.0;
    /** The space between two pages. */
    static final double PAGE_GAP = 14.0;
    /** The sheet is never wider than the viewport minus this, as for a single page. */
    static final double HORIZONTAL_PADDING = 48.0;
    /** The raster budget for the pages kept beside those in view, about 64 MB of pixels. */
    static final double PREFETCH_PIXEL_BUDGET = 16_000_000.0;
    /** The page counted as the current one is the one under this share of the viewport height. */
    private static final double PROBE_SHARE = 0.33;
    /** A page jump leaves this much of the previous page's gap above the page. */
    private static final double JUMP_MARGIN = 8.0;

    /**
     * Renders one page; called off the JavaFX thread. {@code cancelled} turns true once the page
     * is no longer wanted; a renderer that waits for a lock checks it after getting the lock and
     * returns {@code null} instead of rendering.
     */
    interface PageRenderer {
        RenderedPdfPage render(int pageIndex, double zoom, PdfRenderTarget target, BooleanSupplier cancelled)
            throws Exception;
    }

    /** The pages of one open document: their sizes in points and how to render one. */
    record Source(double[] widthPoints, double[] heightPoints, PageRenderer renderer) {
        int count() {
            return widthPoints.length;
        }
    }

    /**
     * A place in the document: the page at the top of the view, how far down that page, as a share of it, and how
     * far to the right the view is.
     */
    record Position(int page, double fraction, double hvalue) {
    }

    private final ScrollPane scroll;
    /** The extra left padding that balances the vertical scroll bar's lane on the right. */
    private double balance;
    private double laidOutWidth;
    private final VBox column = new VBox(PAGE_GAP) {
        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            // The scroll position is set after this pass, not inside it.
            if (pendingPage >= 0) {
                Platform.runLater(PdfPageStack.this::applyPending);
            }
        }
    };
    private final List<Slot> slots = new ArrayList<>();
    private final TreeSet<Integer> live = new TreeSet<>();
    /** The pages that still show their image of the zoom before, scaled, until the new one is there. */
    private final TreeSet<Integer> scaled = new TreeSet<>();
    // PDFBox serializes access to a document. Pick the next page when it becomes free.
    private RenderRequest requested;
    private final Set<Integer> failed = new HashSet<>();
    private final PauseTransition resizePause = new PauseTransition(Duration.millis(150));
    private boolean forward = true;
    private boolean suspended;
    private final PauseTransition detailPause = new PauseTransition(Duration.millis(160));
    private final ImageView detail = new ImageView();
    private final Executor background;
    private final Supplier<PdfRenderTarget> renderTarget;
    private Source source;
    private double zoom = 1.0;
    private long epoch;
    private int currentPage;
    private double[] tops = new double[0];
    private double[] heights = new double[0];
    private double contentHeight;
    /** A scroll position to apply once the column has been laid out at its new size. */
    private int pendingPage = -1;
    private double pendingFraction;
    /** The pending position is the start of a page, shown with a little of the gap above it. */
    private boolean pendingJump;
    /** Where to the right the view goes with it; NaN leaves that as it is. */
    private double pendingHvalue = Double.NaN;
    private IntConsumer onPageChanged = page -> { };
    private Consumer<Throwable> onFailure = failure -> { };
    private Runnable onRendered = () -> { };

    PdfPageStack(Executor background, Supplier<PdfRenderTarget> renderTarget) {
        this.background = background;
        resizePause.setOnFinished(event -> refreshResolution(true));
        detail.setManaged(false);
        detail.setMouseTransparent(true);
        detailPause.setOnFinished(event -> renderDetail());
        this.renderTarget = renderTarget;
        column.setAlignment(Pos.TOP_CENTER);
        column.setPadding(new Insets(PADDING));
        column.getStyleClass().add("pdf-page-viewport");
        scroll = new ScrollPane(column);
        scroll.getStyleClass().add("pdf-page-scroll");
        scroll.setFitToWidth(true);
        scroll.setPannable(true);
        // A page zoomed past the column's width scrolls sideways; the column is never narrower than its page.
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        // The vertical bar's room is always kept. The page is as wide as the view, so a bar that comes and goes
        // with its height changes that height: near the limit the page would jump between two sizes in every frame.
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
        column.heightProperty().addListener((obs, was, now) -> hideIdleScrollBar());
        scroll.hvalueProperty().addListener((obs, was, now) -> scheduleDetail());
        scroll.vvalueProperty().addListener((obs, was, now) -> {
            forward = now.doubleValue() > was.doubleValue();
            scrolled();
        });
        scroll.viewportBoundsProperty().addListener((obs, was, now) -> {
            balanceScrollBar();
            hideIdleScrollBar();
            if (source == null) {
                return;
            }
            // At fractional display scales the parent can alternate between adjacent device
            // pixels. Compare with the width used for the sheets so slow real resizes still add up.
            double scale = renderTarget.get().outputScale();
            if (Math.abs(now.getWidth() - laidOutWidth) * scale > 1.001) {
                relayout(true);
                resizePause.playFromStart();
            } else if (was == null || was.getHeight() != now.getHeight()) {
                applyPending();
                scrolled();
            }
        });
    }

    ScrollPane scrollPane() {
        return scroll;
    }

    void setOnPageChanged(IntConsumer handler) {
        onPageChanged = handler;
    }

    void setOnFailure(Consumer<Throwable> handler) {
        onFailure = handler;
    }

    /** Runs after each page rendered in the background, shown or not: it left garbage behind. */
    void setOnRendered(Runnable handler) {
        onRendered = handler;
    }

    boolean hasPages() {
        return source != null;
    }

    int pageCount() {
        return source == null ? 0 : source.count();
    }

    int currentPage() {
        return currentPage;
    }

    double zoom() {
        return zoom;
    }

    /** The pages that hold a rendered image now, lowest first. */
    List<Integer> renderedPages() {
        return List.copyOf(live);
    }

    /**
     * Shows a document: the page placeholders at {@code zoom}, scrolled to {@code page}. A page
     * already rendered at this zoom may be handed in as {@code seed} so it is not rendered twice.
     */
    void show(Source pages, double newZoom, int page, RenderedPdfPage seed) {
        clearSlots();
        epoch++;
        source = pages;
        zoom = newZoom;
        int count = pages == null ? 0 : pages.count();
        currentPage = count == 0 ? 0 : Math.max(0, Math.min(count - 1, page));
        for (int index = 0; index < count; index++) {
            Slot slot = new Slot();
            slots.add(slot);
        }
        column.getChildren().setAll(slots);
        pendingPage = currentPage;
        pendingFraction = 0;
        pendingJump = true;
        pendingHvalue = Double.NaN;
        sizeSlots();
        if (seed != null && seed.zoom() == newZoom && seed.pageIndex() < count) {
            display(seed.pageIndex(), seed, seed.pixelWidth());
            resizePause.playFromStart();
        }
        onPageChanged.accept(currentPage);
        applyPending();
    }

    /** The place in view, to {@link #restore} when the document is shown again; null without a document. */
    Position position() {
        if (source == null || tops.length == 0) {
            return null;
        }
        if (pendingPage >= 0) {
            return new Position(pendingPage, pendingFraction,
                Double.isNaN(pendingHvalue) ? scroll.getHvalue() : pendingHvalue);
        }
        int page = pageAt(scrollY());
        return new Position(page, (scrollY() - tops[page]) / heights[page], scroll.getHvalue());
    }

    /** Scrolls the document just shown back to {@code position}; null leaves it where it is. */
    void restore(Position position) {
        if (source == null || position == null || position.page() >= source.count()) {
            return;
        }
        pendingPage = position.page();
        pendingFraction = position.fraction();
        pendingJump = false;
        pendingHvalue = position.hvalue();
        applyPending();
    }

    /**
     * Zooms, keeping the page at the top of the view where it is. The pages keep their images, scaled to the new
     * size, until they are rendered at it: no page turns white in between.
     */
    void setZoom(double newZoom) {
        if (source == null || newZoom == zoom) {
            zoom = newZoom;
            return;
        }
        epoch++;
        cancelAllRequests();
        zoom = newZoom;
        pendingHvalue = 0.5;
        markScaled(false);
        relayout(true);
        // A page wider than the view is shown from its middle.
        scroll.setHvalue(0.5);
    }

    /**
     * The window moved to a display of another scale: the pages in view are rendered again for it, keeping their
     * images, scaled, until then. Pages already rendered at the right size are left alone.
     */
    void renderTargetChanged() {
        refreshResolution(false);
    }

    private void refreshResolution(boolean onlyEnlarge) {
        if (source == null || viewportWidth() <= 0) {
            return;
        }
        markScaled(onlyEnlarge);
        if (requested != null && needsRender(requested.index, requested.renderedWidth, onlyEnlarge)) {
            cancelAllRequests();
        }
        refreshWindow();
    }

    private void markScaled(boolean onlyEnlarge) {
        for (Integer index : List.copyOf(live)) {
            if (needsRender(index, slots.get(index).renderedWidth, onlyEnlarge)) {
                live.remove(index);
                scaled.add(index);
            } else {
                slots.get(index).describe(index, source.count(), zoom);
            }
        }
    }

    private boolean needsRender(int index, double width, boolean onlyEnlarge) {
        double delta = renderedWidth(index, zoom, target()) - width;
        // PDFBox rounds the raster to whole pixels. A wider image still works after a resize.
        return delta > 1 || (!onlyEnlarge && delta < -1);
    }

    private double availableWidth() {
        return Math.max(1, viewportWidth() - HORIZONTAL_PADDING - balance);
    }

    private PdfRenderTarget target() {
        return new PdfRenderTarget(availableWidth(), renderTarget.get().outputScale());
    }

    private double renderedWidth(int index, double pageZoom, PdfRenderTarget target) {
        return PdfPagePreview.renderedWidth(
            source.widthPoints()[index], source.heightPoints()[index], pageZoom, target);
    }

    /** Scrolls so that the page starts at the top of the view. */
    void jumpToPage(int page) {
        if (source == null) {
            return;
        }
        int target = Math.max(0, Math.min(source.count() - 1, page));
        pendingPage = -1;
        pendingHvalue = Double.NaN;
        double y = Math.max(0, tops[target] - JUMP_MARGIN);
        setScrollY(y);
        setCurrentPage(target);
        refreshWindow();
    }

    /** Keep just one raster during a short visit to the source XML. No background prefetch while hidden. */
    void suspend() {
        suspended = true;
        resizePause.stop();
        cancelAllRequests();
        for (int index : List.copyOf(live)) {
            if (index != currentPage) {
                slots.get(index).clearImage();
                live.remove(index);
            }
        }
        scaled.forEach(index -> slots.get(index).clearImage());
        scaled.clear();
    }

    void resume() {
        if (suspended) {
            suspended = false;
            refreshResolution(false);
        }
    }

    /** Drops the document and every image; the caller keeps the page and zoom for its return. */
    void release() {
        epoch++;
        source = null;
        clearSlots();
        column.getChildren().clear();
        tops = new double[0];
        heights = new double[0];
        contentHeight = 0;
        pendingPage = -1;
    }

    // -- layout -----------------------------------------------------------------------------

    private double viewportWidth() {
        return scroll.getViewportBounds() == null ? 0 : scroll.getViewportBounds().getWidth();
    }

    /**
     * The viewport is narrower than the card by the vertical scroll bar's lane, which is kept even
     * while the bar is faded out, so a page centred in the viewport sits left of the card's centre.
     * The same width is added to the column's left padding, which centres the page in the card.
     */
    private void balanceScrollBar() {
        var bounds = scroll.getViewportBounds();
        // What the viewport leaves of the pane's own width is the bar's lane, whatever the bar's state.
        double lane = bounds == null || scroll.getWidth() <= 0 ? 0
            : Math.max(0, scroll.getWidth() - scroll.getInsets().getLeft() - scroll.getInsets().getRight()
                - bounds.getWidth());
        if (Math.abs(lane - balance) > 0.01) {
            balance = lane;
            column.setPadding(new Insets(PADDING, PADDING, PADDING, PADDING + lane));
        }
    }

    /** The bar shows only while the pages are taller than the view. */
    private void hideIdleScrollBar() {
        scroll.pseudoClassStateChanged(PeppolDetailsView.NO_OVERFLOW, column.getHeight() <= viewportHeight() + 0.5);
    }

    private double viewportHeight() {
        return scroll.getViewportBounds() == null ? 0 : scroll.getViewportBounds().getHeight();
    }

    /** The placeholder sizes follow the zoom and the viewport; the position arithmetic is rebuilt. */
    private void sizeSlots() {
        if (source == null) {
            return;
        }
        laidOutWidth = viewportWidth();
        double available = availableWidth();
        int count = source.count();
        tops = new double[count];
        heights = new double[count];
        double y = PADDING;
        for (int index = 0; index < count; index++) {
            double width = PdfPagePreview.displayWidth(source.widthPoints()[index], available, zoom);
            double height = Math.max(1.0, width * source.heightPoints()[index]
                / Math.max(1.0, source.widthPoints()[index]));
            slots.get(index).setPageSize(width, height);
            tops[index] = y;
            heights[index] = height;
            y += height + PAGE_GAP;
        }
        contentHeight = count == 0 ? 0 : y - PAGE_GAP + PADDING;
    }

    /** The slots change size: keep the page that was at the top of the view at the top of it. */
    private void relayout(boolean keepPosition) {
        clearDetail();
        if (source == null) {
            return;
        }
        if (keepPosition && pendingPage < 0) {
            int page = pageAt(scrollY());
            pendingPage = page;
            pendingJump = false;
            pendingFraction = heights.length == 0 ? 0
                : Math.max(0, Math.min(1, (scrollY() - tops[page]) / heights[page]));
        }
        sizeSlots();
        applyPending();
    }

    private void applyPending() {
        if (source == null || pendingPage < 0) {
            return;
        }
        if (viewportHeight() <= 0 || !syncFromLayout()) {
            return;
        }
        int page = Math.min(pendingPage, source.count() - 1);
        double y = tops[page] + pendingFraction * heights[page];
        if (pendingJump && page > 0) {
            y = Math.max(0, y - JUMP_MARGIN);
        }
        pendingPage = -1;
        if (!Double.isNaN(pendingHvalue)) {
            scroll.setHvalue(pendingHvalue);
            pendingHvalue = Double.NaN;
        }
        setScrollY(y);
        setCurrentPage(pageAtProbe());
        refreshWindow();
    }

    /**
     * Takes the page positions from the laid-out column, which snaps every slot to the pixel
     * grid and so drifts from the arithmetic at a fractional UI scale. False while the column
     * has not yet been laid out at the sizes just set.
     */
    private boolean syncFromLayout() {
        int count = slots.size();
        if (count == 0 || column.getHeight() <= 0) {
            return false;
        }
        for (int index : new int[] {0, count - 1}) {
            Slot slot = slots.get(index);
            if (slot.getHeight() < slot.getPrefHeight() - 0.01 || slot.getHeight() > slot.getPrefHeight() + 1.01) {
                return false;
            }
        }
        for (int index = 0; index < count; index++) {
            Slot slot = slots.get(index);
            tops[index] = slot.getLayoutY();
            heights[index] = slot.getHeight();
        }
        contentHeight = column.getHeight();
        return true;
    }

    private double maxScroll() {
        return Math.max(0, contentHeight - viewportHeight());
    }

    private double scrollY() {
        return scroll.getVvalue() * maxScroll();
    }

    private void setScrollY(double y) {
        double max = maxScroll();
        scroll.setVvalue(max <= 0 ? 0 : Math.max(0, Math.min(1, y / max)));
    }

    /** The page whose slot, with the gap after it, holds the vertical position {@code y}. */
    int pageAt(double y) {
        if (tops.length == 0) {
            return 0;
        }
        int low = 0;
        int high = tops.length - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (tops[middle] <= y) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    private int pageAtProbe() {
        if (tops.length == 0) {
            return 0;
        }
        double y = scrollY();
        if (maxScroll() > 0 && y >= maxScroll() - 1.0) {
            return tops.length - 1;
        }
        return pageAt(y + viewportHeight() * PROBE_SHARE);
    }

    private void scrolled() {
        if (source == null || pendingPage >= 0) {
            return;
        }
        setCurrentPage(pageAtProbe());
        refreshWindow();
    }

    private void setCurrentPage(int page) {
        if (page != currentPage) {
            currentPage = page;
            onPageChanged.accept(page);
        }
    }

    // -- lazy rendering ---------------------------------------------------------------------

    /** The pages that should hold an image: those in view and, within the budget, their neighbours. */
    int[] wantedRange() {
        if (source == null || tops.length == 0) {
            return new int[] {0, -1};
        }
        double top = scrollY();
        double bottom = top + Math.max(1.0, viewportHeight());
        int first = pageAt(top);
        if (first + 1 < tops.length && top >= tops[first] + heights[first] && bottom > tops[first + 1]) {
            first++; // Top edge in the gap. The preceding sheet is a neighbour, not a visible page.
        }
        int last = Math.min(tops.length - 1, pageAt(bottom));
        // A page whose slot starts below the view's bottom edge is not in view.
        while (last > first && tops[last] >= bottom) {
            last--;
        }
        double scale = Math.max(1.0, renderTarget.get().outputScale());
        double pixels = 0;
        for (int index = first; index <= last; index++) {
            pixels += pagePixels(index, scale);
        }
        int from = first;
        int to = last;
        if (first > 0 && pixels + pagePixels(first - 1, scale) <= PREFETCH_PIXEL_BUDGET) {
            from = first - 1;
            pixels += pagePixels(first - 1, scale);
        }
        if (last + 1 < tops.length && pixels + pagePixels(last + 1, scale) <= PREFETCH_PIXEL_BUDGET) {
            to = last + 1;
        }
        return new int[] {from, to};
    }

    private double pagePixels(int index, double scale) {
        Slot slot = slots.get(index);
        double expected = Math.min(PdfPagePreview.MAX_RENDER_PIXELS, slot.pageWidth * scale * slot.pageHeight * scale);
        var image = slot.view.getImage();
        return image == null ? expected : Math.max(expected, image.getWidth() * image.getHeight());
    }

    private void refreshWindow() {
        if (suspended || source == null || viewportWidth() <= 0 || viewportHeight() <= 0) {
            return;
        }
        clearDetail();
        int[] range = wantedRange();
        for (Integer index : List.copyOf(live)) {
            if (index < range[0] || index > range[1]) {
                slots.get(index).clearImage();
                live.remove(index);
            }
        }
        scaled.removeIf(index -> {
            boolean outside = index < range[0] || index > range[1];
            if (outside) {
                slots.get(index).clearImage();
            }
            return outside;
        });
        failed.removeIf(index -> index < range[0] || index > range[1]);
        if (requested != null) {
            if (requested.index >= range[0] && requested.index <= range[1]) {
                return;
            }
            requested.cancel();
            requested = null;
        }
        double top = scrollY();
        double bottom = top + viewportHeight();
        // Largest visible portion first. Break ties (including the neighbours) in the direction of travel.
        int next = -1;
        double most = -1;
        for (int index = range[0]; index <= range[1]; index++) {
            if (live.contains(index) || failed.contains(index)) {
                continue;
            }
            double visible = Math.max(0, Math.min(bottom, tops[index] + heights[index]) - Math.max(top, tops[index]));
            if (visible > most || (forward && visible == most)) {
                next = index;
                most = visible;
            }
        }
        if (next >= 0) {
            request(next, target());
        } else {
            scheduleDetail();
        }
    }

    private void clearDetail() {
        detailPause.stop();
        if (requested != null && requested.target.detail() != null) {
            requested.cancel();
            requested = null;
        }
        if (detail.getParent() instanceof Slot slot) {
            slot.getChildren().remove(detail);
            detail.setImage(null);
        }
    }

    private void scheduleDetail() {
        clearDetail();
        if (zoom > 1 && !suspended && requested == null && live.contains(currentPage)) {
            Slot slot = slots.get(currentPage);
            if (slot.pageWidth * renderTarget.get().outputScale() > slot.renderedWidth * 1.05) {
                detailPause.playFromStart();
            }
        }
    }

    /** Only one sharper inset, after panning stops and all ordinary pages are ready. */
    private void renderDetail() {
        if (scroll.getScene() == null || scroll.getScene().getWindow() == null || !live.contains(currentPage)
            || requested != null || suspended) {
            return;
        }
        Slot slot = slots.get(currentPage);
        var bounds = slot.view.sceneToLocal(scroll.localToScene(scroll.getLayoutBounds()));
        if (bounds == null) {
            return;
        }
        PdfRenderTarget target = target();
        double scale = target.outputScale();
        int left = Math.max(0, (int) Math.floor(bounds.getMinX() * scale));
        int top = Math.max(0, (int) Math.floor(bounds.getMinY() * scale));
        int right = (int) Math.min(Math.floor(slot.pageWidth * scale), Math.ceil(bounds.getMaxX() * scale));
        int bottom = (int) Math.min(Math.floor(slot.pageHeight * scale), Math.ceil(bounds.getMaxY() * scale));
        Detail part = new Detail(left, top, right - left, bottom - top);
        if (!part.fits()) {
            return;
        }
        double pixels = (long) part.width() * part.height();
        for (int index : live) {
            pixels += pagePixels(index, scale);
        }
        if (pixels <= PREFETCH_PIXEL_BUDGET && scaled.isEmpty()) {
            request(currentPage, new PdfRenderTarget(target.viewportWidth(), scale, part));
        }
    }

    private void request(int index, PdfRenderTarget target) {
        long requestedEpoch = epoch;
        Source pages = source;
        double requestedZoom = zoom;
        RenderRequest request = new RenderRequest(index, target, renderedWidth(index, requestedZoom, target));
        requested = request;
        try {
            background.execute(() -> {
                if (request.cancelled) {
                    return;
                }
                RenderedPdfPage rendered = null;
                Throwable failure = null;
                try {
                    rendered = pages.renderer().render(index, requestedZoom, target, () -> request.cancelled);
                } catch (Exception | LinkageError | OutOfMemoryError exception) {
                    // A LinkageError (a native image missing a registration) must still end the
                    // request, and a page too large for the heap is a failed render of that page.
                    failure = exception;
                }
                // Also for a request cancelled meanwhile: completed() drops its page but reports the work.
                RenderedPdfPage done = rendered;
                Throwable failed = failure;
                Platform.runLater(() -> completed(index, requestedEpoch, request, pages, done, failed));
            });
        } catch (RuntimeException rejected) {
            requested = null;
            onFailure.accept(rejected);
        }
    }

    private void completed(int index, long requestedEpoch, RenderRequest request, Source pages,
        RenderedPdfPage page, Throwable failure) {
        onRendered.run();
        if (requestedEpoch != epoch || pages != source || request.cancelled) {
            return;
        }
        requested = null;
        Detail part = request.target.detail();
        if (part != null) {
            // Enhancement only. Keep the complete, capped page on an unsupported or failed inset.
            if (page != null && live.contains(index)) {
                Slot slot = slots.get(index);
                double scale = request.target.outputScale();
                detail.setImage(PdfPagePreview.toImage(page));
                detail.setFitWidth(part.width() / scale);
                detail.setFitHeight(part.height() / scale);
                detail.relocate(slot.view.getLayoutX() + part.x() / scale, slot.view.getLayoutY() + part.y() / scale);
                slot.getChildren().add(detail);
            }
            return;
        }
        if (failure != null) {
            failed.add(index);
            onFailure.accept(failure);
        } else {
            display(index, page, request.renderedWidth);
        }
        refreshWindow();
    }

    private void display(int index, RenderedPdfPage page, double renderedWidth) {
        slots.get(index).setImage(page);
        slots.get(index).renderedWidth = renderedWidth;
        live.add(index);
        scaled.remove(index);
    }

    private void dropImages() {
        for (Integer index : live) {
            slots.get(index).clearImage();
        }
        live.clear();
        scaled.forEach(index -> slots.get(index).clearImage());
        scaled.clear();
    }

    private void cancelAllRequests() {
        clearDetail();
        if (requested != null) {
            requested.cancel();
            requested = null;
        }
        failed.clear();
    }

    private void clearSlots() {
        resizePause.stop();
        forward = true;
        suspended = false;
        dropImages();
        cancelAllRequests();
        slots.clear();
    }

    /** One render asked of the background executor; {@code cancelled} is read on its thread. */
    private static final class RenderRequest {
        private final int index;
        private final PdfRenderTarget target;
        private final double renderedWidth;
        private volatile boolean cancelled;

        RenderRequest(int index, PdfRenderTarget target, double renderedWidth) {
            this.index = index;
            this.target = target;
            this.renderedWidth = renderedWidth;
        }

        void cancel() {
            cancelled = true;
        }
    }

    /** One page's place in the column: a white sheet of the page's size that holds its image while rendered. */
    private static final class Slot extends StackPane {
        private final ImageView view = new ImageView();
        private double pageWidth = 1;
        private double pageHeight = 1;
        /** The width its image was asked for at; see {@link PdfPagePreview#renderedWidth}. */
        private double renderedWidth;

        Slot() {
            getStyleClass().add("pdf-page-slot");
            view.setPreserveRatio(true);
            view.setVisible(false);
            getChildren().add(view);
        }

        void setPageSize(double width, double height) {
            pageWidth = width;
            pageHeight = height;
            setMinSize(width, height);
            setPrefSize(width, height);
            setMaxSize(width, height);
            view.setFitWidth(width);
        }

        void setImage(RenderedPdfPage page) {
            view.setImage(PdfPagePreview.toImage(page));
            view.setVisible(true);
            describe(page.pageIndex(), page.pageCount(), page.zoom());
        }

        void describe(int index, int count, double zoom) {
            view.setAccessibleText(Messages.text("page.accessible", index + 1, count, Math.round(zoom * 100)));
        }

        void clearImage() {
            // JavaFX does not pass a change inside a hidden tab to its renderer; hiding the view as well
            // as dropping the image makes sure the old pixels are released.
            view.setImage(null);
            view.setVisible(false);
        }
    }
}

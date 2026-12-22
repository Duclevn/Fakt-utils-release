package com.facturxutils.desktop;

import java.awt.print.Book;
import java.awt.print.PageFormat;
import java.awt.print.Paper;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.IOException;
import java.util.Arrays;
import javafx.print.JobSettings;
import javafx.print.PageOrientation;
import javafx.print.PageRange;
import javafx.print.PrintSides;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.OrientationRequested;
import javafx.print.PrintColor;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.standard.Chromaticity;
import javax.print.attribute.standard.Copies;
import javax.print.attribute.standard.PageRanges;
import javax.print.attribute.standard.Sides;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.printing.PDFPrintable;
import org.apache.pdfbox.printing.Scaling;

@FunctionalInterface
interface PdfPrinter {
    void print(byte[] bytes, Selection selection, Cancellation cancellation) throws IOException, PrinterException;

    /** Snapshot the owned dialog's choices on the FX thread. No UI objects cross to AWT. */
    record Selection(String printer, PageFormat page, HashPrintRequestAttributeSet attributes) {
        static Selection from(String name, JobSettings settings) {
            var layout = settings.getPageLayout();
            return from(name, layout.getPaper(), layout.getPageOrientation(), settings.getCopies(),
                settings.getPrintColor(), settings.getPrintSides(), settings.getPageRanges());
        }

        static Selection from(String name, javafx.print.Paper stock, PageOrientation orientation,
            int copies, PrintColor color, PrintSides sides, PageRange... ranges) {
            var attributes = new HashPrintRequestAttributeSet();
            attributes.add(new Copies(copies));
            attributes.add(color == PrintColor.COLOR ? Chromaticity.COLOR : Chromaticity.MONOCHROME);
            attributes.add(switch (sides) {
                case DUPLEX -> Sides.DUPLEX;
                case TUMBLE -> Sides.TUMBLE;
                default -> Sides.ONE_SIDED;
            });
            if (ranges != null && ranges.length > 0) {
                attributes.add(new PageRanges(Arrays.stream(ranges)
                    .map(range -> new int[] {range.getStartPage(), range.getEndPage()}).toArray(int[][]::new)));
            }
            double width = stock.getWidth();
            double height = stock.getHeight();
            attributes.add(MediaSize.findMedia((float) width / 72, (float) height / 72, MediaSize.INCH));
            attributes.add(switch (orientation) {
                case LANDSCAPE -> OrientationRequested.LANDSCAPE;
                case REVERSE_LANDSCAPE -> OrientationRequested.REVERSE_LANDSCAPE;
                case REVERSE_PORTRAIT -> OrientationRequested.REVERSE_PORTRAIT;
                default -> OrientationRequested.PORTRAIT;
            });
            // Let the driver constrain the full sheet to its hardware margins in validatePage.
            Paper paper = new Paper();
            paper.setSize(width, height);
            paper.setImageableArea(0, 0, width, height);
            PageFormat format = new PageFormat();
            format.setPaper(paper);
            format.setOrientation(switch (orientation) {
                case LANDSCAPE -> PageFormat.LANDSCAPE;
                case REVERSE_LANDSCAPE -> PageFormat.REVERSE_LANDSCAPE;
                default -> PageFormat.PORTRAIT;
            });
            return new Selection(name, format, attributes);
        }
    }

    final class Cancellation {
        private volatile PrinterJob job;
        private volatile boolean cancelled;

        void cancel() {
            cancelled = true;
            PrinterJob running = job;
            if (running != null) {
                running.cancel();
            }
        }
    }

    static void orientAnnex(org.apache.pdfbox.pdmodel.PDPage page, PageFormat sheet) {
        var box = page.getCropBox();
        boolean sideways = page.getRotation() % 180 != 0;
        boolean landscape = sideways ? box.getHeight() > box.getWidth() : box.getWidth() > box.getHeight();
        if (landscape && sheet.getOrientation() == PageFormat.PORTRAIT) {
            page.setRotation((page.getRotation() + 90) % 360);
        }
    }

    PdfPrinter SYSTEM = (bytes, selection, cancellation) -> {
        try (var pdf = Loader.loadPDF(bytes)) {
            PrinterJob job = PrinterJob.getPrinterJob();
            job.setPrintService(Arrays.stream(PrinterJob.lookupPrintServices())
                .filter(service -> service.getName().equals(selection.printer())).findFirst()
                .orElseThrow(() -> new PrinterException(selection.printer())));
            cancellation.job = job;
            PageFormat sheet = job.validatePage(selection.page());
            for (var page : pdf.getPages()) {
                orientAnnex(page, sheet);
            }
            Book pages = new Book();
            pages.append(new PDFPrintable(pdf, Scaling.SHRINK_TO_FIT, false, 0, true),
                sheet, pdf.getNumberOfPages());
            job.setPageable(pages);
            if (cancellation.cancelled) {
                throw new java.awt.print.PrinterAbortException();
            }
            job.print(selection.attributes());
        }
    };
}

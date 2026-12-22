package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.print.PageFormat;
import javafx.print.*;
import javax.print.attribute.standard.*;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

class PdfPrinterTest {
    @Test
    void selectionPreservesPhysicalSheetAndJobOptions() {
        var selected = PdfPrinter.Selection.from("test", Paper.NA_LETTER, PageOrientation.LANDSCAPE,
            3, PrintColor.COLOR, PrintSides.DUPLEX, new PageRange(2, 4), new PageRange(7, 7));
        assertEquals(PageFormat.LANDSCAPE, selected.page().getOrientation());
        assertEquals(792, selected.page().getImageableWidth());
        assertEquals(612, selected.page().getPaper().getWidth());
        var attrs = selected.attributes();
        assertEquals(MediaSizeName.NA_LETTER, attrs.get(Media.class));
        assertEquals(OrientationRequested.LANDSCAPE, attrs.get(OrientationRequested.class));
        assertEquals(new Copies(3), attrs.get(Copies.class));
        assertEquals(Sides.DUPLEX, attrs.get(Sides.class));
        assertEquals(new PageRanges("2-4,7"), attrs.get(PageRanges.class));
    }

    @Test
    void portraitUsesFullSheetBeforeDriverValidationAndRotatesOnlyLandscapeContent() {
        var selected = PdfPrinter.Selection.from("test", Paper.A4, PageOrientation.PORTRAIT,
            1, PrintColor.MONOCHROME, PrintSides.ONE_SIDED);
        assertEquals(MediaSizeName.ISO_A4, selected.attributes().get(Media.class));
        assertEquals(Paper.A4.getWidth(), selected.page().getImageableWidth());
        var annex = new PDPage(new PDRectangle(800, 500));
        PdfPrinter.orientAnnex(annex, selected.page());
        assertEquals(90, annex.getRotation());
        PdfPrinter.orientAnnex(annex, selected.page());
        assertEquals(90, annex.getRotation());
    }
}

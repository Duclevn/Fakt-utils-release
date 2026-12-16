import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.DeflaterOutputStream;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceCMYK;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromA3;

/**
 * Writes synthetic smoke fixtures for tools/native-desktop/ui-flows.ps1: a CII XML, a Factur-X
 * EN 16931 PDF built from it, and a second Factur-X PDF whose page embeds raster images (RGB,
 * JPEG, DeviceCMYK and ICC-based RGB). The images exercise the AWT image and LittleCMS code that
 * the PDF preview reaches through awt.dll and lcms.dll; a native image that lacks the JNI
 * registrations of those classes cannot render such a page. Nothing here is a real invoice: the
 * pixels are generated gradients. Run with the shaded desktop JAR and the compiled desktop tests
 * (they hold the synthetic invoice) on the class path:
 * java -cp facturx-desktop/target/test-classes;facturx-desktop/target/fakt-utils-X.jar tools/native-desktop/MakeFixtures.java <out-dir>
 */
public final class MakeFixtures {
    private static final int SIZE = 96;

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Files.createDirectories(out);
        Class<?> test = Class.forName("com.facturxutils.desktop.worker.InvoiceWorkerClientTest");
        Method method = test.getDeclaredMethod("validInvoiceXml", String.class);
        method.setAccessible(true);
        byte[] cii = ((String) method.invoke(null, "SMOKE-0001")).getBytes(StandardCharsets.UTF_8);
        Files.write(out.resolve("smoke-cii.xml"), cii);

        Path plain = out.resolve("plain.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(0.5f);
                content.addRect(100, 500, 300, 200);
                content.fill();
            }
            document.save(plain.toFile());
        }
        export(plain, cii, out.resolve("smoke-facturx.pdf"));

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            BufferedImage gradient = gradient();
            PDImageXObject rgb = LosslessFactory.createFromImage(document, gradient);
            PDImageXObject jpeg = JPEGFactory.createFromImage(document, gradient);
            PDImageXObject cmyk = new PDImageXObject(document, new ByteArrayInputStream(deflate(cmykPixels())),
                COSName.FLATE_DECODE, SIZE, SIZE, 8, PDDeviceCMYK.INSTANCE);
            PDStream profile = new PDStream(document,
                new ByteArrayInputStream(ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData()),
                COSName.FLATE_DECODE);
            profile.getCOSObject().setInt(COSName.N, 3);
            PDImageXObject icc = new PDImageXObject(document, new ByteArrayInputStream(deflate(rgbPixels())),
                COSName.FLATE_DECODE, SIZE, SIZE, 8, PDColorSpace.create(iccArray(profile)));
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(rgb, 60, 600, 200, 200);
                content.drawImage(jpeg, 300, 600, 200, 200);
                content.drawImage(cmyk, 60, 340, 200, 200);
                content.drawImage(icc, 300, 340, 200, 200);
            }
            document.save(plain.toFile());
        }
        export(plain, cii, out.resolve("smoke-facturx-images.pdf"));

        Files.delete(plain);
        System.out.println("fixtures written to " + out);
    }

    private static void export(Path plain, byte[] cii, Path target) throws Exception {
        try (ZUGFeRDExporterFromA3 exporter = new ZUGFeRDExporterFromA3()) {
            exporter.load(plain.toString()).setProfile("EN16931").setXML(cii).export(target.toString());
        }
    }

    private static BufferedImage gradient() {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                image.setRGB(x, y, (x * 255 / SIZE) << 16 | (y * 255 / SIZE) << 8 | ((x + y) * 255 / (2 * SIZE)));
            }
        }
        return image;
    }

    private static byte[] rgbPixels() {
        byte[] pixels = new byte[SIZE * SIZE * 3];
        int at = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                pixels[at++] = (byte) (x * 255 / SIZE);
                pixels[at++] = (byte) (y * 255 / SIZE);
                pixels[at++] = (byte) ((x + y) * 255 / (2 * SIZE));
            }
        }
        return pixels;
    }

    private static byte[] cmykPixels() {
        byte[] pixels = new byte[SIZE * SIZE * 4];
        int at = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                pixels[at++] = (byte) (x * 255 / SIZE);
                pixels[at++] = (byte) (y * 255 / SIZE);
                pixels[at++] = (byte) (255 - x * 255 / SIZE);
                pixels[at++] = (byte) (((x + y) % 32) * 4);
            }
        }
        return pixels;
    }

    private static COSArray iccArray(PDStream profile) {
        COSArray array = new COSArray();
        array.add(COSName.ICCBASED);
        array.add(profile.getCOSObject());
        return array;
    }

    private static byte[] deflate(byte[] raw) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(bytes)) {
            deflater.write(raw);
        }
        return bytes.toByteArray();
    }
}

package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxException;
import com.facturxutils.core.InvoiceSourceType;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.SignedPdfSaveException;
import com.facturxutils.core.ValidationReport;
import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import javafx.scene.image.PixelBuffer;
import javafx.scene.image.PixelFormat;

class FacturxDesktopLauncherTest {
    @TempDir
    Path temporaryDirectory;

    private String previousNativeCacheRoot;

    @BeforeEach
    void isolateNativeCache() {
        previousNativeCacheRoot = System.getProperty(NativeLibraryCache.CACHE_ROOT_PROPERTY);
        System.setProperty(
            NativeLibraryCache.CACHE_ROOT_PROPERTY,
            temporaryDirectory.resolve("native-cache").toString());
    }

    @AfterEach
    void restoreNativeCache() {
        if (previousNativeCacheRoot == null) {
            System.clearProperty(NativeLibraryCache.CACHE_ROOT_PROPERTY);
        } else {
            System.setProperty(NativeLibraryCache.CACHE_ROOT_PROPERTY, previousNativeCacheRoot);
        }
    }

    @Test
    void runsCommandsAndOpensInvoicesInTheWindow() {
        for (String command : List.of("inspect", "extract", "validate", "save", "help", "--help", "--version", "validte")) {
            assertTrue(FacturxDesktopLauncher.isCommand(new String[] {command, "invoice.xml"}), command);
            assertTrue(FacturxDesktopLauncher.isCommand(new String[] {command}), command);
        }
        for (String invoice : List.of("invoice.pdf", "C:\\invoices\\R\u00e9f 1.XML", " invoice.PDF ", "missing.xml", "", "-psn_0_1")) {
            assertFalse(FacturxDesktopLauncher.isCommand(new String[] {invoice}), invoice);
        }
        assertFalse(FacturxDesktopLauncher.isCommand(new String[0]));
    }

    @Test
    void appliesDesktopMemoryBudgetsAndPreservesExplicitOverrides() {
        assertEquals(List.of(
            "-Xms32m",
            "-Xmx512m",
            "-XX:ReservedCodeCacheSize=64m",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=20",
            "-XX:TieredStopAtLevel=1"),
            FacturxDesktopLauncher.desktopJvmOptions(List.of()));

        List<String> overridden = FacturxDesktopLauncher.desktopJvmOptions(List.of(
            "-Xmx768m", "-XX:ReservedCodeCacheSize=96m", "-XX:TieredStopAtLevel=4"));
        assertTrue(overridden.contains("-Xmx768m"));
        assertTrue(overridden.contains("-XX:ReservedCodeCacheSize=96m"));
        assertTrue(overridden.contains("-XX:TieredStopAtLevel=4"));
        assertTrue(overridden.contains("-Xms32m"));
    }

    @Test
    void onlyMacOsGetsTheDockIconAndOnlyWhenItWasExtracted() throws IOException {
        assertEquals(List.of(), FacturxDesktopLauncher.dockOptions("macos-arm64", temporaryDirectory));
        Path icon = Files.createFile(temporaryDirectory.resolve("peppol-utils-dock.png"));
        assertEquals(List.of("-Xdock:icon=" + icon),
            FacturxDesktopLauncher.dockOptions("macos-arm64", temporaryDirectory));
        assertEquals(List.of(), FacturxDesktopLauncher.dockOptions("windows-x64", temporaryDirectory));
    }

    @Test
    void macOsNeedsAnArm64Java() {
        String os = System.getProperty("os.name");
        String architecture = System.getProperty("os.arch");
        try {
            System.setProperty("os.name", "Mac OS X");
            System.setProperty("os.arch", "aarch64");
            assertEquals("macos-arm64", FacturxDesktopLauncher.currentPlatform());
            System.setProperty("os.arch", "x86_64");
            assertThrows(IllegalStateException.class, FacturxDesktopLauncher::currentPlatform);
        } finally {
            System.setProperty("os.name", os);
            System.setProperty("os.arch", architecture);
        }
    }

    @Test
    void repeatedJvmOptionsKeepTheLastValueLikeTheJvm() {
        List<String> effective = FacturxDesktopLauncher.desktopJvmOptions(List.of(
            "-Xmx512m", "-XX:TieredStopAtLevel=1", "-Xmx1g", "-XX:TieredStopAtLevel=4"));

        assertEquals(1, effective.stream().filter(option -> option.startsWith("-Xmx")).count());
        assertTrue(effective.contains("-Xmx1g"));
        assertTrue(effective.contains("-XX:TieredStopAtLevel=4"));
        assertFalse(effective.contains("-XX:TieredStopAtLevel=1"));
    }

    @Test
    void pdfRenderBudgetCapsAFullPageBelowFourMillionPixels() {
        double widthPoints = 595.0;
        double heightPoints = 842.0;
        double dpi = PdfPagePreview.cappedRenderDpi(widthPoints, heightPoints, 420.0);
        long width = Math.round(widthPoints * dpi / 72.0);
        long height = Math.round(heightPoints * dpi / 72.0);

        assertTrue(width * height <= 4_010_000L,
            () -> "rendered pixel budget was " + width * height);
        assertTrue(dpi < 420.0);
    }

    @Test
    void pdfRenderBudgetHoldsForPagesTooLargeForOneDpi() {
        // A small file can declare an enormous page; a 1 DPI floor used to render 2777 x 2777 pixels of it.
        double[][] pages = {
            {200_000.0, 200_000.0}, {14_400.0, 14_400.0}, {1_000_000.0, 50.0}, {50.0, 1_000_000.0},
            {5_000.0, 5_000.0}, {595.0, 842.0}, {1.0, 1.0}, {0.0, 0.0}};
        for (double[] page : pages) {
            double dpi = PdfPagePreview.cappedRenderDpi(page[0], page[1], 420.0);
            double scale = dpi / 72.0;
            double pixels = Math.max(1.0, Math.ceil(page[0] * scale)) * Math.max(1.0, Math.ceil(page[1] * scale));
            assertTrue(dpi > 0.0, () -> "dpi must stay positive for " + page[0] + " x " + page[1]);
            assertTrue(pixels <= 4_000_000.0,
                () -> page[0] + " x " + page[1] + " points rendered " + pixels + " pixels at " + dpi + " dpi");
        }
        assertTrue(PdfPagePreview.cappedRenderDpi(200_000.0, 200_000.0, 420.0) < 1.0);
    }

    @Test
    void renderedImageOfAnOversizedPageStaysWithinThePixelBudget() throws Exception {
        try (org.apache.pdfbox.pdmodel.PDDocument document = new org.apache.pdfbox.pdmodel.PDDocument()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage(
                new org.apache.pdfbox.pdmodel.common.PDRectangle(200_000f, 200_000f)));
            double dpi = PdfPagePreview.cappedRenderDpi(200_000.0, 200_000.0, 420.0);

            java.awt.image.BufferedImage image = new org.apache.pdfbox.rendering.PDFRenderer(document)
                .renderImageWithDPI(0, (float) dpi, org.apache.pdfbox.rendering.ImageType.ARGB);

            assertTrue((long) image.getWidth() * image.getHeight() <= 4_000_000L,
                () -> "rendered " + image.getWidth() + " x " + image.getHeight());
        }
    }

    @Test
    void pdfPixelBufferUsesTheJavaFxSupportedPremultipliedFormat() {
        int premultiplied = PdfPagePreview.premultiplyArgb(0x80ff8040);

        PixelBuffer<IntBuffer> buffer = assertDoesNotThrow(() -> new PixelBuffer<>(
            1,
            1,
            IntBuffer.wrap(new int[] {premultiplied}),
            PixelFormat.getIntArgbPreInstance()));

        assertEquals(0x80804020, premultiplied);
        assertEquals(PixelFormat.Type.INT_ARGB_PRE, buffer.getPixelFormat().getType());
    }

    @Test
    void reusesCompletedNativeCacheWithoutOverwritingFiles() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("application.jar");
        String platform = "test-platform";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {1, 2, 3, 4});

        Path firstDirectory = FacturxDesktopLauncher.extractNatives(
                applicationJar,
                platform,
                resourcePrefix);
        Path cachedLibrary = firstDirectory.resolve("native-library.bin");
        FileTime sentinelTime = FileTime.fromMillis(1_700_000_000_000L);
        Files.setLastModifiedTime(cachedLibrary, sentinelTime);

        Path secondDirectory = FacturxDesktopLauncher.extractNatives(
                applicationJar,
                platform,
                resourcePrefix);

        assertEquals(firstDirectory, secondDirectory);
        assertEquals(sentinelTime, Files.getLastModifiedTime(cachedLibrary));
        assertTrue(Files.isRegularFile(firstDirectory.resolve(".complete")));
        assertTrue(DesktopFileSecurity.isOwnerOnly(firstDirectory, true));
    }

    @Test
    void warmMetadataHitSkipsFullDigestVerification() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("warm-application.jar");
        String platform = "test-platform-warm";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {5, 6, 7, 8});

        NativeLibraryCache.resetFullDigestOperationsForTests();
        Path firstDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);
        long firstExtractionDigests = NativeLibraryCache.fullDigestOperationsForTests();

        Path secondDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);

        assertEquals(firstDirectory, secondDirectory);
        assertEquals(firstExtractionDigests,
            NativeLibraryCache.fullDigestOperationsForTests(),
            "an unchanged owner-private cache should use the warm metadata index");
    }

    @Test
    void sameSizeNativeRewriteWithMetadataChangeFallsBackToFullVerification() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("tampered-application.jar");
        String platform = "test-platform-tampered";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        byte[] original = new byte[] {10, 20, 30, 40};
        createJar(applicationJar, resourcePrefix + "native-library.bin", original);

        NativeLibraryCache.resetFullDigestOperationsForTests();
        Path nativeDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);
        long firstExtractionDigests = NativeLibraryCache.fullDigestOperationsForTests();
        Path cachedLibrary = nativeDirectory.resolve("native-library.bin");
        FileTime originalNativeTime = Files.getLastModifiedTime(cachedLibrary);
        // A same-owner attacker preserving size, mtime and file-key is outside
        // the owner-private cache threat boundary documented by the cache.
        Files.write(cachedLibrary, new byte[] {40, 30, 20, 10});
        Files.setLastModifiedTime(
            cachedLibrary,
            FileTime.fromMillis(originalNativeTime.toMillis() + 10_000));

        Path verifiedDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);

        assertArrayEquals(original,
            Files.readAllBytes(verifiedDirectory.resolve("native-library.bin")));
        assertTrue(NativeLibraryCache.fullDigestOperationsForTests() > firstExtractionDigests,
            "changed cache metadata should fall back to full digest verification");
        assertTrue(DesktopFileSecurity.isOwnerOnly(
            verifiedDirectory.resolve("native-library.bin"), false));
    }

    @Test
    void changedApplicationJarMetadataForcesFullDigestAndRefreshesNativeCache() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("changed-application.jar");
        String platform = "test-platform-changed-jar";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {1, 2, 3, 4});

        NativeLibraryCache.resetFullDigestOperationsForTests();
        Path firstDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);
        long firstExtractionDigests = NativeLibraryCache.fullDigestOperationsForTests();
        FileTime originalJarTime = Files.getLastModifiedTime(applicationJar);

        createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {9, 8, 7, 6});
        Files.setLastModifiedTime(
            applicationJar,
            FileTime.fromMillis(originalJarTime.toMillis() + 10_000));

        Path refreshedDirectory = FacturxDesktopLauncher.extractNatives(
            applicationJar, platform, resourcePrefix);

        assertTrue(!firstDirectory.equals(refreshedDirectory));
        assertArrayEquals(new byte[] {9, 8, 7, 6},
            Files.readAllBytes(refreshedDirectory.resolve("native-library.bin")));
        assertTrue(NativeLibraryCache.fullDigestOperationsForTests() > firstExtractionDigests,
            "changed application metadata should force a full JAR digest");
    }

    @Test
    void saveContinuationCannotRunBeforePdfCloseCompletes() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch closeStarted = new CountDownLatch(1);
        CountDownLatch releaseClose = new CountDownLatch(1);
        AtomicBoolean closed = new AtomicBoolean();
        try {
            CompletableFuture<Void> close = FacturxDesktopApp.closeResourceAsync(
                executor,
                () -> {
                    closeStarted.countDown();
                    assertTrue(releaseClose.await(5, TimeUnit.SECONDS));
                    closed.set(true);
                },
                "test-pdf-close");
            assertTrue(closeStarted.await(5, TimeUnit.SECONDS));
            AtomicBoolean saveStarted = new AtomicBoolean();
            CompletableFuture<Void> save = close.thenRun(() -> {
                saveStarted.set(true);
                assertTrue(closed.get());
            });

            assertTrue(!saveStarted.get(), "save must wait while PDFBox close is in progress");
            releaseClose.countDown();
            save.get(5, TimeUnit.SECONDS);
            assertTrue(saveStarted.get());
        } finally {
            releaseClose.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void offersUnsignedRecoveryForSignatureFailureFromEitherSavePathOnly() {
        SignedPdfSaveException cleanXmlSignatureFailure = new SignedPdfSaveException(
            Path.of("signed-invoice.pdf"),
            new ValidationReport(),
            "signature digest failure");
        SignedPdfSaveException saveAnywaySignatureFailure = new SignedPdfSaveException(
            Path.of("signed-invoice.pdf"),
            new ValidationReport(),
            "signature digest failure after Save anyway");
        FacturxDocument facturxPdf = testDocument(InvoiceSourceType.PDF, "Factur-X EN 16931");

        // No SaveOptions or Save-anyway flag is involved: both a clean XML
        // save and a Save-anyway path are eligible once core classified the
        // failure as signature-specific.
        assertTrue(FacturxDesktopApp.canOfferUnsignedTestCopy(cleanXmlSignatureFailure, facturxPdf));
        assertTrue(FacturxDesktopApp.canOfferUnsignedTestCopy(saveAnywaySignatureFailure, facturxPdf));

        assertFalse(FacturxDesktopApp.canOfferUnsignedTestCopy(
            new FacturxException("ordinary PDF save failure"), facturxPdf));
        assertFalse(FacturxDesktopApp.canOfferUnsignedTestCopy(
            cleanXmlSignatureFailure,
            testDocument(InvoiceSourceType.XML, "Factur-X EN 16931")));
        assertFalse(FacturxDesktopApp.canOfferUnsignedTestCopy(
            cleanXmlSignatureFailure,
            testDocument(InvoiceSourceType.PDF, "ZUGFeRD EN 16931")));
    }

    private static FacturxDocument testDocument(InvoiceSourceType sourceType, String profileName) {
        return new FacturxDocument(
            Path.of(sourceType == InvoiceSourceType.PDF ? "invoice.pdf" : "invoice.xml"),
            sourceType,
            sourceType == InvoiceSourceType.PDF ? 1 : 0,
            new byte[0],
            "",
            new InvoiceSummary(
                "", "", "", "", "", "", 0, "", "", "", "", "", profileName, ""),
            new ValidationReport(),
            "");
    }

    @Test
    void rejectsAUserCacheRootThatIsAPrecreatedSymlink() throws Exception {
        Path outside = temporaryDirectory.resolve("outside");
        Files.createDirectories(outside);
        Path cacheRoot = temporaryDirectory.resolve("native-cache");
        try {
            Files.createSymbolicLink(cacheRoot, outside);
        } catch (UnsupportedOperationException | IOException exception) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                "symbolic-link creation is not available on this platform");
            return;
        }

        Path applicationJar = temporaryDirectory.resolve("symlink-application.jar");
        String platform = "test-platform-symlink";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {1});

        org.junit.jupiter.api.Assertions.assertThrows(
            IOException.class,
            () -> FacturxDesktopLauncher.extractNatives(applicationJar, platform, resourcePrefix));
    }

    @Test
    void defaultNativeCacheDoesNotUseSharedTemporaryDirectory() throws Exception {
        System.clearProperty(NativeLibraryCache.CACHE_ROOT_PROPERTY);
        try {
            Path root = NativeLibraryCache.cacheRoot();
            Path sharedTemporaryRoot = Path.of(System.getProperty("java.io.tmpdir"))
                .toAbsolutePath().normalize();
            assertTrue(!root.startsWith(sharedTemporaryRoot.resolve("peppol-utils")), root.toString());
            assertTrue(root.getFileName().toString().equals("native-cache"), root.toString());
        } finally {
            System.setProperty(
                NativeLibraryCache.CACHE_ROOT_PROPERTY,
                temporaryDirectory.resolve("native-cache").toString());
        }
    }

    @Test
    void boundsNativeArtifactRetentionAfterSuccessfulExtraction() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("retention-application.jar");
        String platform = "test-platform-retention";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        Path currentDirectory = null;
        for (int index = 0; index < 7; index++) {
            createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {(byte) index});
            currentDirectory = NativeLibraryCache.extract(applicationJar, platform, resourcePrefix);
            Thread.sleep(5L);
        }

        Path scopedRoot = currentDirectory.getParent().getParent();
        long artifactCount;
        try (var entries = Files.list(scopedRoot)) {
            artifactCount = entries
                .filter(path -> path.getFileName().toString().matches("[0-9a-f]{64}"))
                .count();
        }
        assertTrue(artifactCount <= 5, "native cache retained " + artifactCount + " artifacts");
        assertTrue(Files.isRegularFile(currentDirectory.resolve(".complete")));
    }

    @Test
    void keepsAnOlderNativeArtifactWhileItsProcessLifetimeLockIsHeld() throws Exception {
        Path applicationJar = temporaryDirectory.resolve("live-retention-application.jar");
        String platform = "test-platform-live-retention";
        String resourcePrefix = "META-INF/peppol-utils-natives/" + platform + "/";
        Path inUseDirectory = null;
        Path currentDirectory = null;
        try {
            createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {0});
            inUseDirectory = NativeLibraryCache.extract(applicationJar, platform, resourcePrefix);
            assertTrue(NativeLibraryCache.retainUsageLock(inUseDirectory));

            for (int index = 1; index <= 7; index++) {
                createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {(byte) index});
                currentDirectory = NativeLibraryCache.extract(applicationJar, platform, resourcePrefix);
            }

            assertTrue(Files.isDirectory(inUseDirectory));
        } finally {
            NativeLibraryCache.releaseUsageLockForTests();
        }
        assertTrue(currentDirectory != null);
        // Releasing/deleting the usage marker refreshes the artifact
        // directory timestamp, so add enough newer artifacts to move it
        // beyond the normal recent-version retention window.
        for (int index = 8; index <= 13; index++) {
            createJar(applicationJar, resourcePrefix + "native-library.bin", new byte[] {(byte) index});
            currentDirectory = NativeLibraryCache.extract(applicationJar, platform, resourcePrefix);
        }
        NativeLibraryCache.pruneCacheForTests(currentDirectory);
        assertTrue(!Files.exists(inUseDirectory), "released stale artifact should be prunable");
    }

    private static void createJar(Path jarPath, String entryName, byte[] content)
            throws IOException {
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jarPath))) {
            output.putNextEntry(new JarEntry(entryName));
            output.write(content);
            output.closeEntry();
        }
    }
}

package com.facturxutils.desktop;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Properties;

import com.facturxutils.desktop.worker.InvoiceWorkerMain;

/**
 * Entry point of the GraalVM native-image desktop, the single Windows executable that is both
 * the JavaFX window and the invoice worker.
 *
 * <ul>
 *   <li>{@code --job <dir>} runs the one-shot invoice worker in this same executable; the
 *       worker's command line stays exactly {@code --job <dir>} (the image is built with
 *       {@code -H:-ParseRuntimeOptions}).</li>
 *   <li>Any other command line opens the JavaFX window. JavaFX loads its DLLs from the
 *       {@code javafx} folder beside the executable, and the {@code cacerts} file beside it is
 *       the trust store for the Peppol lookup.</li>
 * </ul>
 *
 * The desktop starts its own executable as the worker; see {@code InvoiceWorkerClient}. The
 * universal JAR does not use this class: it starts through {@link FacturxDesktopLauncher}.
 */
public final class NativeDesktopMain {
    /** Command-line switch that turns this executable into the invoice worker. */
    static final String WORKER_SWITCH = "--job";
    /** Folder beside the executable that holds the JavaFX Windows DLLs. */
    static final String JAVAFX_DIRECTORY = "javafx";
    /** JDK trust store copied beside the executable by the build. */
    static final String TRUST_STORE_FILE_NAME = "cacerts";

    /** Most free heap, in bytes, the window keeps for its next allocations after a collection. */
    static final long WINDOW_MAX_HEAP_FREE = 4L * 1024 * 1024;
    /** How long a closed window waits for a normal exit before the process is halted. */
    static final long EXIT_GRACE_MILLIS = 5_000;
    /** GraalVM's public API for changing a run-time option of the running image. */
    private static final String RUNTIME_OPTIONS_CLASS = "org.graalvm.nativeimage.RuntimeOptions";

    private static final String LIBRARY_PATH_PROPERTY = "java.library.path";
    private static final String TRUST_STORE_PROPERTY = "javax.net.ssl.trustStore";

    private NativeDesktopMain() {
    }

    public static void main(String[] args) {
        if (isWorkerCommand(args)) {
            InvoiceWorkerMain.main(args);
            return;
        }
        limitWindowFreeHeap();
        configureUiRuntime(System.getProperties(), currentExecutable());
        FacturxDesktopApp.main(args);
        exitAfterWindowCloses();
    }

    /**
     * Ends the process once the window has closed. A thread that never returns (work the user
     * cancelled, say) would otherwise keep the executable running without a window. If exiting
     * itself hangs, the process is halted after {@link #EXIT_GRACE_MILLIS}.
     */
    static void exitAfterWindowCloses() {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(EXIT_GRACE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Runtime.getRuntime().halt(0);
        }, "exit-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        System.exit(0);
    }

    /**
     * The image's built-in heap settings are the worker's (see native-image.args). After a
     * collection the serial collector keeps empty heap chunks for the next allocations, up to
     * about the size of the young generation; the window caps that reserve, so an idle window
     * gives the memory back to Windows. Of the heap sizes, only this one can change once the
     * image runs (the young generation and maximum heap sizes are fixed at start-up). The worker
     * never runs this method, so its settings, and its command line, stay as built.
     */
    static void limitWindowFreeHeap() {
        try {
            Class.forName(RUNTIME_OPTIONS_CLASS)
                .getMethod("set", String.class, Object.class)
                .invoke(null, "MaxHeapFree", WINDOW_MAX_HEAP_FREE);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            // On a JVM the class is absent or the call fails; the window keeps the defaults.
        }
    }

    /** True when the command line asks for the worker role. */
    static boolean isWorkerCommand(String[] args) {
        return args != null && args.length > 0 && WORKER_SWITCH.equals(args[0]);
    }

    /**
     * Point JavaFX at its DLL folder and the TLS stack at the bundled trust store. Only
     * properties the executable's folder can supply are touched, and a trust store the caller
     * configured explicitly is kept. Mutates only the supplied properties.
     */
    static void configureUiRuntime(Properties properties, Path executable) {
        if (executable == null) {
            return;
        }
        Path directory = executable.toAbsolutePath().normalize().getParent();
        if (directory == null) {
            return;
        }
        Path javafx = directory.resolve(JAVAFX_DIRECTORY);
        if (Files.isDirectory(javafx, LinkOption.NOFOLLOW_LINKS)) {
            properties.setProperty(LIBRARY_PATH_PROPERTY, javafx.toString());
        }
        Path trustStore = directory.resolve(TRUST_STORE_FILE_NAME);
        String configured = properties.getProperty(TRUST_STORE_PROPERTY);
        if ((configured == null || configured.isBlank())
                && Files.isRegularFile(trustStore, LinkOption.NOFOLLOW_LINKS)) {
            properties.setProperty(TRUST_STORE_PROPERTY, trustStore.toString());
        }
    }

    private static Path currentExecutable() {
        return ProcessHandle.current().info().command()
            .map(Path::of)
            .orElse(null);
    }
}

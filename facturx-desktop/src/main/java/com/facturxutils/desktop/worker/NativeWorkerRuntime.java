package com.facturxutils.desktop.worker;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;

/**
 * Start-up settings that only a GraalVM native-image worker needs. On a JVM
 * every method is a no-op, so the JVM worker keeps its exact behaviour: its
 * headless flag and trust store come from the command line and the runtime.
 */
final class NativeWorkerRuntime {
    /** JDK trust store copied next to the native executable by the build. */
    static final String TRUST_STORE_FILE_NAME = "cacerts";

    private static final String IMAGE_CODE_PROPERTY = "org.graalvm.nativeimage.imagecode";
    private static final String TRUST_STORE_PROPERTY = "javax.net.ssl.trustStore";
    private static final String HEADLESS_PROPERTY = "java.awt.headless";
    /** Where the JDK puts the Unix domain socket files of its NIO pipes (on Windows, a selector's wake-up). */
    static final String UNIX_DOMAIN_TMPDIR_PROPERTY = "jdk.net.unixdomain.tmpdir";

    private NativeWorkerRuntime() {
    }

    /** True only inside a running native image (the build-time value is "buildtime"). */
    static boolean isNativeImage() {
        return "runtime".equals(System.getProperty(IMAGE_CODE_PROPERTY));
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * Apply the native-only start-up settings. The JVM worker receives the
     * same headless flag as a launcher option, and a native image has no
     * {@code java.home} for the JDK's default trust store, so it gets the
     * bundled JDK trust store instead.
     */
    static void prepare() {
        if (!isNativeImage()) {
            return;
        }
        Path executable = ProcessHandle.current().info().command()
            .map(Path::of).orElse(null);
        configure(System.getProperties(), executable);
        if (isWindows()) {
            configureUnixDomainDirectory(System.getProperties(), WorkerPaths.configuredJobsRoot());
        }
    }

    /**
     * Keeps the JDK's Unix domain socket files out of AppData. On Windows every NIO selector (dnsjava
     * sends its DNS queries through one) wakes itself through a pipe made of an AF_UNIX socket whose
     * file the JDK creates in %TEMP%, below AppData. When the executable runs from a Microsoft Store
     * package (C:\Program Files\WindowsApps), Windows virtualizes AppData for it, and connecting to
     * that socket file can fail (STATUS_IO_REPARSE_TAG_NOT_HANDLED, seen on Windows build 26300): the
     * selector cannot open, and every Peppol lookup then failed with "network error" before any
     * packet was sent. The jobs directory below the user's home is outside AppData, private to the
     * user and created by the window before it starts a job. An explicit setting is kept.
     */
    static void configureUnixDomainDirectory(Properties properties, Path directory) {
        String configured = properties.getProperty(UNIX_DOMAIN_TMPDIR_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return;
        }
        if (directory != null && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            properties.setProperty(UNIX_DOMAIN_TMPDIR_PROPERTY,
                directory.toAbsolutePath().normalize().toString());
        }
    }

    /** Testable core of {@link #prepare()}; mutates only the supplied properties. */
    static void configure(Properties properties, Path executable) {
        properties.setProperty(HEADLESS_PROPERTY, "true");
        String configured = properties.getProperty(TRUST_STORE_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return;
        }
        bundledTrustStore(executable).ifPresent(
            store -> properties.setProperty(TRUST_STORE_PROPERTY, store.toString()));
    }

    /** The trust store shipped beside the executable, when it is a regular file. */
    static Optional<Path> bundledTrustStore(Path executable) {
        if (executable == null) {
            return Optional.empty();
        }
        Path parent = executable.toAbsolutePath().normalize().getParent();
        if (parent == null) {
            return Optional.empty();
        }
        Path store = parent.resolve(TRUST_STORE_FILE_NAME);
        return Files.isRegularFile(store, LinkOption.NOFOLLOW_LINKS)
            ? Optional.of(store)
            : Optional.empty();
    }
}

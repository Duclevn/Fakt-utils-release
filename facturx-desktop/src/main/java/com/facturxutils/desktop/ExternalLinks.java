package com.facturxutils.desktop;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Opens a web page in the user's browser without AWT. {@code java.awt.Desktop.browse} on the JavaFX application
 * thread froze the native Windows window for good (2.4.1, the About links and Check for updates' page), so the
 * page is handed to the operating system's own opener as a separate process: {@code rundll32
 * url.dll,FileProtocolHandler} on Windows, {@code open} on macOS and {@code xdg-open} elsewhere. Callers run
 * this off the JavaFX application thread and only for an https link.
 */
final class ExternalLinks {
    private ExternalLinks() {
    }

    /** Starts the opener for the https page and returns at once; the browser comes up on its own. */
    static void open(String url) throws IOException {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException(Messages.text("only.https.links.can.be.opened"));
        }
        new ProcessBuilder(command(System.getProperty("os.name", ""), System.getenv("SystemRoot"), uri))
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start();
    }

    /** The opener's command line for an operating system; Windows names rundll32 by its full path. */
    static List<String> command(String osName, String systemRoot, URI uri) {
        String os = osName.toLowerCase(Locale.ROOT);
        String page = uri.toASCIIString();
        if (os.startsWith("windows")) {
            Path root = Path.of(systemRoot == null || systemRoot.isBlank() ? "C:\\Windows" : systemRoot);
            Path rundll32 = root.resolve("System32").resolve("rundll32.exe");
            return List.of(Files.isRegularFile(rundll32) ? rundll32.toString() : "rundll32.exe",
                "url.dll,FileProtocolHandler", page);
        }
        if (os.startsWith("mac")) {
            return List.of("/usr/bin/open", page);
        }
        return List.of("xdg-open", page);
    }
}

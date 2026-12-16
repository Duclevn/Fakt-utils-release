package com.facturxutils.desktop.worker;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * About &gt; Check for updates: asks GitHub which release is the newest, only when the user runs the command.
 *
 * <p>One HEAD request to a fixed address. GitHub answers it with a redirect to the newest release, whose
 * version is read from that address; the redirect is not followed. Nothing about the user, the installed
 * version or an invoice is sent, and nothing is downloaded.
 */
public final class UpdateCheck {
    public static final String RELEASE_PAGE = "https://github.com/Duclevn/Fakt-utils-release/releases/latest";
    public static final String STORE_PAGE = "https://apps.microsoft.com/detail/9n5h0wng3qsj";
    private static final Pattern RELEASE_ADDRESS = Pattern.compile(
        "https://github\\.com/Duclevn/Fakt-utils-release/releases/tag/v([0-9]{1,4}(?:\\.[0-9]{1,4}){2})");
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,4}(?:\\.[0-9]{1,4}){2}");
    private static final int TIMEOUT_MILLIS = 10_000;

    private UpdateCheck() {
    }

    /** The newest released version, such as {@code 2.3.0}, asked for now. */
    static String newestRelease() throws IOException {
        return newestRelease(URI.create(RELEASE_PAGE));
    }

    static String newestRelease(URI page) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) page.toURL().openConnection();
        try {
            connection.setRequestMethod("HEAD");
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(TIMEOUT_MILLIS);
            connection.setReadTimeout(TIMEOUT_MILLIS);
            // Java would name its own version here.
            connection.setRequestProperty("User-Agent", "Fakt-utils");
            int status;
            try {
                status = connection.getResponseCode();
            } catch (IOException failure) {
                throw new IOException("GitHub could not be reached. Check the internet connection and try again.", failure);
            }
            String version = releaseVersion(status, connection.getHeaderField("Location"));
            if (version == null) {
                throw new IOException("GitHub did not name the newest release (HTTP status " + status + ").");
            }
            return version;
        } finally {
            connection.disconnect();
        }
    }

    /** The version in the release address GitHub redirects to, or null for any other answer. */
    static String releaseVersion(int status, String location) {
        if (status < 300 || status > 399 || location == null) {
            return null;
        }
        Matcher matcher = RELEASE_ADDRESS.matcher(location);
        return matcher.matches() ? matcher.group(1) : null;
    }

    /** True for a version this class can compare; a development build has none. */
    public static boolean isVersion(String text) {
        return text != null && VERSION.matcher(text).matches();
    }

    /** True when {@code released} is newer than {@code installed}; both are versions ({@link #isVersion}). */
    public static boolean isNewer(String released, String installed) {
        return Arrays.compare(numbers(released), numbers(installed)) > 0;
    }

    private static int[] numbers(String version) {
        return Arrays.stream(version.split("\\.")).mapToInt(Integer::parseInt).toArray();
    }

    /** True when this process runs from a Microsoft Store (MSIX) install, which the Store updates. */
    public static boolean isStoreInstall() {
        return isStorePath(ProcessHandle.current().info().command().orElse(""));
    }

    static boolean isStorePath(String executable) {
        return executable.replace('/', '\\').toLowerCase(java.util.Locale.ROOT).contains("\\windowsapps\\");
    }
}

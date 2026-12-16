package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class UpdateCheckTest {
    private static final String TAG = "https://github.com/Duclevn/Fakt-utils-release/releases/tag/";

    @Test
    void readsTheVersionFromTheReleaseAddressOnly() {
        assertEquals("2.3.0", UpdateCheck.releaseVersion(302, TAG + "v2.3.0"));
        assertEquals("10.20.30", UpdateCheck.releaseVersion(301, TAG + "v10.20.30"));
        assertNull(UpdateCheck.releaseVersion(200, TAG + "v2.3.0"));
        assertNull(UpdateCheck.releaseVersion(302, null));
        for (String other : List.of("https://github.com/Duclevn/Fakt-utils-release/releases", TAG + "v2.3", TAG + "2.3.0",
            TAG + "v2.3.0-rc1", TAG + "v2.3.0/../x", TAG + "v99999.0.0", TAG.replace("https", "http") + "v2.3.0",
            "https://example.com/Duclevn/Fakt-utils-release/releases/tag/v2.3.0", "https://github.com/login")) {
            assertNull(UpdateCheck.releaseVersion(302, other), other);
        }
    }

    @Test
    void comparesVersionsByNumber() {
        assertTrue(UpdateCheck.isNewer("2.10.0", "2.9.15"));
        assertTrue(UpdateCheck.isNewer("3.0.0", "2.99.99"));
        assertFalse(UpdateCheck.isNewer("2.3.0", "2.3.0"));
        assertFalse(UpdateCheck.isNewer("2.2.3", "2.3.0"));
        assertFalse(UpdateCheck.isVersion("development build"));
        assertFalse(UpdateCheck.isVersion(null));
    }

    @Test
    void knowsAStoreInstallByItsFolder() {
        assertTrue(UpdateCheck.isStorePath(
            "C:\\Program Files\\WindowsApps\\Publisher.Peppol-utils_2.3.0.0_x64__abc\\Fakt-utils.exe"));
        assertFalse(UpdateCheck.isStorePath("D:\\Profile\\AppData\\Local\\Programs\\Fakt-utils\\Fakt-utils.exe"));
        assertFalse(UpdateCheck.isStorePath(""));
    }

    @Test
    void sendsOneHeadRequestWithoutDetailsAndDoesNotFollowTheRedirect() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                + exchange.getRequestHeaders().getFirst("User-Agent") + " "
                + exchange.getRequestHeaders().containsKey("Cookie"));
            if (exchange.getRequestURI().getPath().equals("/latest")) {
                exchange.getResponseHeaders().set("Location", TAG + "v2.4.1");
                exchange.sendResponseHeaders(302, -1);
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertEquals("2.4.1", UpdateCheck.newestRelease(URI.create(base + "/latest")));
            assertEquals(List.of("HEAD /latest Fakt-utils false"), requests);
            IOException refused = assertThrows(IOException.class,
                () -> UpdateCheck.newestRelease(URI.create(base + "/other")));
            assertTrue(refused.getMessage().contains("404"), refused.getMessage());
        } finally {
            server.stop(0);
        }
    }
}

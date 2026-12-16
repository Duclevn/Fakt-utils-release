package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helger.httpclient.HttpClientFactory;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The HTTP exchange of the Directory client against a loopback server: its deadline and its refusals. */
class HelgerPeppolDirectoryClientTest {
    private static final String PAGE = "<resultlist total-result-count=\"0\" first-result-index=\"0\"/>";
    private HttpServer server;
    private final AtomicInteger flushed = new AtomicInteger();
    private final CountDownLatch release = new CountDownLatch(1);
    private URI host;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/search/1.0/xml", exchange -> {
            String path = exchange.getRequestURI().getRawQuery();
            try (exchange) {
                if (path.contains("q=fast")) {
                    byte[] body = PAGE.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                } else if (path.contains("q=trickle")) {
                    // A steady answer: a byte every 100 ms never stalls a read, but never ends either.
                    exchange.sendResponseHeaders(200, 0);
                    trickle(exchange.getResponseBody());
                } else if (path.contains("q=limited")) {
                    // A refusal whose body is held open until the test ends.
                    exchange.getResponseHeaders().add("Retry-After", "30");
                    exchange.sendResponseHeaders(429, 0);
                    exchange.getResponseBody().write('<');
                    exchange.getResponseBody().flush();
                    try {
                        release.await(60, TimeUnit.SECONDS);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                    }
                } else {
                    exchange.sendResponseHeaders(404, -1);
                }
            }
        });
        server.start();
        host = URI.create("http://localhost:" + server.getAddress().getPort() + "/");
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    private void trickle(OutputStream body) {
        try {
            body.write("<resultlist total-result-count=\"1\" first-result-index=\"0\"><!--".getBytes(StandardCharsets.UTF_8));
            for (int index = 0; index < 600; index++) {
                body.write('x');
                body.flush();
                flushed.incrementAndGet();
                Thread.sleep(100);
            }
        } catch (IOException | InterruptedException exception) {
            // The client went away.
        }
    }

    @Test
    void readsAnAnswerThatEndsInTime() throws IOException {
        PeppolDirectoryClient.Response response = HelgerPeppolDirectoryClient.fetch(host,
            new PeppolDirectoryQuery("fast"), Duration.ofSeconds(5));
        assertEquals(200, response.statusCode());
        assertEquals(PAGE, new String(response.body(), StandardCharsets.UTF_8));
    }

    @Test
    void aSteadyAnswerStopsAtTheDeadline() {
        long started = System.nanoTime();
        IOException failure = assertThrows(IOException.class, () -> HelgerPeppolDirectoryClient.fetch(host,
            new PeppolDirectoryQuery("trickle"), Duration.ofSeconds(2)));
        long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertTrue(millis < 6_000, "took " + millis + " ms");
        assertTrue(failure.getMessage().contains("did not answer within 2 seconds"), failure.getMessage());
        // The body really was arriving, a byte at a time, when the deadline ended the exchange.
        assertTrue(flushed.get() >= 5, "flushed " + flushed.get() + " bytes");
    }

    @Test
    void aRefusalIsReportedWithoutReadingItsBody() throws IOException {
        long started = System.nanoTime();
        PeppolDirectoryClient.Response response = HelgerPeppolDirectoryClient.fetch(host,
            new PeppolDirectoryQuery("limited"), Duration.ofSeconds(30));
        long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        assertEquals(429, response.statusCode());
        assertEquals(30, response.retryAfterSeconds());
        // The body is still held open: the answer came back without waiting for it, far before the deadline.
        assertEquals(1, release.getCount());
        assertTrue(millis < 15_000, "took " + millis + " ms");

        assertEquals(404, HelgerPeppolDirectoryClient.fetch(host, new PeppolDirectoryQuery("other"),
            Duration.ofSeconds(5)).statusCode());
    }

    @Test
    void namesAreResolvedByTheJdkNotByDnsjava() {
        // Helger's NonCachingDnsResolver (the setting off) queries through dnsjava, whose UDP socket binds the
        // wildcard address and makes Windows Firewall ask the user to allow the app on the network.
        assertSame(SystemDefaultDnsResolver.INSTANCE,
            new HttpClientFactory(HelgerPeppolDirectoryClient.settings()).createDNSResolver());
    }
}

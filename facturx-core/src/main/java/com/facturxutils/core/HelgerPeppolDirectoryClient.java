package com.facturxutils.core;

import com.facturxutils.core.internal.InterruptibleInputStream;
import com.helger.httpclient.HttpClientSettings;
import com.helger.pd.searchclient.PDSearchClient;
import com.helger.pd.searchclient.PDSearchQuery;
import com.helger.peppolid.peppol.doctype.EPredefinedDocumentTypeIdentifier;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.Timeout;

/**
 * Queries the public Peppol Directory search API (version 1.0, XML) with Philip
 * Helger's {@code peppol-directory-searchclient}: {@link PDSearchQuery} builds the
 * query and {@link PDSearchClient} the URL and the HTTP client. The answer is read
 * here, bounded in size and time, and parsed by {@link PeppolDirectoryResultParser}
 * with the hardened XML parser rather than by the library's JAXB reader, so an
 * element the Directory adds later does not break the search.
 *
 * <p>Only what the user typed and the chosen filters are sent. HTTPS only, no
 * redirects, no retries, and the JDK's own resolver: Helger's "DNS client cache"
 * setting picks {@code SystemDefaultDnsResolver} when on and its dnsjava-based
 * {@code NonCachingDnsResolver} when off, and dnsjava's UDP socket would bind the
 * wildcard address. The whole exchange, the
 * answer's body included, ends after {@link #REQUEST_TIMEOUT}: a slow but steady
 * answer cannot outlast it.
 */
final class HelgerPeppolDirectoryClient implements PeppolDirectoryClient {
    static final URI PRODUCTION_HOST = URI.create("https://directory.peppol.eu/");
    static final URI TEST_HOST = URI.create("https://test-directory.peppol.eu/");
    /** A page of 20 matches is a few tens of kilobytes; a participant with very many document types stays far below this. */
    static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final int MAX_RETRY_AFTER_SECONDS = 24 * 60 * 60;

    @Override
    public Response fetch(PeppolDirectoryQuery query, PeppolEnvironment environment) throws IOException {
        return fetch(host(environment), query, REQUEST_TIMEOUT);
    }

    /**
     * One search page from {@code host}. The exchange runs on its own virtual thread and the
     * caller waits at most {@code deadlineAfter}: a stalled DNS lookup, connection or body
     * cannot hold it longer. At the deadline the request is cancelled, which closes its
     * connection; a thread still blocked in name resolution ends with that resolution.
     */
    static Response fetch(URI host, PeppolDirectoryQuery query, Duration deadlineAfter) throws IOException {
        PDSearchClient client = new PDSearchClient(host, settings());
        HttpGet request = new HttpGet(client.getSearchURL(searchQuery(query)));
        request.setHeader("Accept", "application/xml");
        // An answer the handler has already read (a status without a body, say) stands even when the
        // client then fails to drain or close the connection.
        AtomicReference<Response> produced = new AtomicReference<>();
        CompletableFuture<Response> exchange = new CompletableFuture<>();
        exchange.whenComplete((answer, failure) -> closeQuietly(client));
        Thread.ofVirtual().name("peppol-directory-search").start(() -> {
            try {
                exchange.complete(client.getHttpClientManager().execute(request, response -> {
                    Response answer = response(response);
                    produced.set(answer);
                    if (answer.statusCode() != 200) {
                        // Nothing more is read from a refusal: drop the connection instead of draining its body.
                        request.cancel();
                    }
                    return answer;
                }));
            } catch (Throwable failure) {
                exchange.completeExceptionally(failure);
            }
        });
        try {
            return exchange.get(deadlineAfter.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            request.cancel();
            Response answer = produced.get();
            if (answer != null) {
                return answer;
            }
            throw new IOException("The Peppol Directory did not answer within "
                + deadlineAfter.toSeconds() + " seconds.", timeout);
        } catch (ExecutionException failed) {
            Response answer = produced.get();
            if (answer != null) {
                return answer;
            }
            Throwable cause = failed.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IOException(cause);
        } catch (InterruptedException interrupted) {
            request.cancel();
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("The Peppol Directory search was interrupted.");
        }
    }

    private static void closeQuietly(PDSearchClient client) {
        try {
            client.close();
        } catch (Exception exception) {
            // Nothing is left to read from it.
        }
    }

    static URI host(PeppolEnvironment environment) {
        return environment == PeppolEnvironment.PRODUCTION ? PRODUCTION_HOST : TEST_HOST;
    }

    static HttpClientSettings settings() {
        return new HttpClientSettings()
            // On means the JDK resolver; off would mean dnsjava and a wildcard UDP socket.
            .setUseDNSClientCache(true)
            .setFollowRedirects(false)
            .setRetryCount(0)
            .setDisableAutomaticRetries(true)
            .setUseKeepAlive(false)
            .setConnectionRequestTimeout(Timeout.ofSeconds(5))
            .setConnectTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.of(REQUEST_TIMEOUT));
    }

    /** The library query for one page: the text as a generic term, plus the filters. */
    static PDSearchQuery searchQuery(PeppolDirectoryQuery query) {
        PDSearchQuery search = PDSearchQuery.createGeneric(query.text());
        if (!query.countryCode().isEmpty()) {
            search.countryCode(query.countryCode());
        }
        if (query.billingInvoicesOnly()) {
            search.documentTypeID(EPredefinedDocumentTypeIdentifier
                .urn_oasis_names_specification_ubl_schema_xsd_Invoice_2__Invoice__urn_cen_eu_en16931_2017_compliant_urn_fdc_peppol_eu_2017_poacc_billing_3_0__2_1);
        }
        search.setResultPageCount(PeppolDirectoryQuery.PAGE_SIZE);
        search.setResultPageIndex(query.pageIndex());
        return search;
    }

    static Response response(ClassicHttpResponse response) throws IOException {
        int status = response.getCode();
        if (status == 429) {
            return new Response(status, null,
                retryAfterSeconds(response.getFirstHeader("Retry-After"), Instant.now()));
        }
        HttpEntity entity = response.getEntity();
        if (status != 200 || entity == null) {
            return new Response(status, null, -1);
        }
        if (entity.getContentLength() > MAX_RESPONSE_BYTES) {
            throw new IOException("The Peppol Directory answer exceeds its size limit.");
        }
        try (InputStream body = new InterruptibleInputStream(entity.getContent(), REQUEST_TIMEOUT, () -> false)) {
            byte[] bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) {
                throw new IOException("The Peppol Directory answer exceeds its size limit.");
            }
            return new Response(status, bytes, -1);
        }
    }

    /**
     * Retry-After in seconds, from either form HTTP allows: a number of seconds or an
     * HTTP date (counted from {@code now}). Anything unreadable counts as not named (-1).
     */
    static int retryAfterSeconds(Header header, Instant now) {
        if (header == null || header.getValue() == null) {
            return -1;
        }
        String value = header.getValue().strip();
        if (!value.isEmpty() && value.chars().allMatch(Character::isDigit)) {
            try {
                return (int) Math.min(Long.parseLong(value), MAX_RETRY_AFTER_SECONDS);
            } catch (NumberFormatException exception) {
                return MAX_RETRY_AFTER_SECONDS;
            }
        }
        Instant until = httpDate(value, now);
        if (until == null) {
            return -1;
        }
        return (int) Math.clamp(Duration.between(now, until).toSeconds(), 0, MAX_RETRY_AFTER_SECONDS);
    }

    /** IMF-fixdate (RFC 1123), and the obsolete RFC 850 and asctime forms HTTP recipients must also read. */
    static Instant httpDate(String value, Instant now) {
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException exception) {
            // Another form.
        }
        try {
            // RFC 850: a two-digit year that would be more than 50 years ahead is in the past century.
            DateTimeFormatter rfc850 = new DateTimeFormatterBuilder()
                .appendPattern("EEEE, dd-MMM-")
                .appendValueReduced(ChronoField.YEAR, 2, 2,
                    LocalDate.ofInstant(now, ZoneOffset.UTC).minusYears(49))
                .appendPattern(" HH:mm:ss 'GMT'")
                .toFormatter(Locale.ENGLISH);
            return LocalDateTime.parse(value, rfc850).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException exception) {
            // Another form.
        }
        try {
            DateTimeFormatter asctime = DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss yyyy", Locale.ENGLISH);
            return LocalDateTime.parse(value, asctime).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }
}

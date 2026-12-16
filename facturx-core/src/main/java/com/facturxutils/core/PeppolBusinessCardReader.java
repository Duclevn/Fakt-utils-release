package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import com.facturxutils.core.internal.InterruptibleInputStream;
import com.helger.peppolid.IParticipantIdentifier;
import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.impl.routing.SystemDefaultRoutePlanner;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.Timeout;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

final class PeppolBusinessCardReader {
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /**
     * The SMP client already ships Apache HttpClient 5, so the Business Card
     * uses it too instead of loading a second HTTP stack. Redirects are
     * followed by hand below, to keep them on the SMP host.
     */
    private static final CloseableHttpClient HTTP_CLIENT = HttpClients.custom()
        .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
            .setDefaultConnectionConfig(ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(5))
                .setSocketTimeout(Timeout.of(REQUEST_TIMEOUT))
                .build())
            .build())
        .setDefaultRequestConfig(RequestConfig.custom()
            .setConnectionRequestTimeout(Timeout.ofSeconds(5))
            .setResponseTimeout(Timeout.of(REQUEST_TIMEOUT))
            .setRedirectsEnabled(false)
            .build())
        .setRoutePlanner(new SystemDefaultRoutePlanner(ProxySelector.getDefault()))
        .disableRedirectHandling()
        .disableAutomaticRetries()
        .disableCookieManagement()
        .disableAuthCaching()
        .build();

    /** What one HTTP exchange produced: a redirect target, a body, or nothing usable. */
    record Exchange(String location, byte[] body) {
        static final Exchange NONE = new Exchange(null, null);
    }

    private PeppolBusinessCardReader() {
    }

    static List<PeppolBusinessEntity> fetch(String smpUrl, IParticipantIdentifier participant) {
        try {
            URI origin = URI.create(trailingSlash(smpUrl) + "businesscard/" + participant.getURIEncoded());
            if (!isHttps(origin)) {
                return List.of();
            }
            URI current = origin;
            for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
                if (Thread.currentThread().isInterrupted()) {
                    // The lookup was cancelled; keep the flag for the owning thread.
                    return List.of();
                }
                HttpGet request = new HttpGet(current);
                request.setHeader("Accept", "application/xml, text/xml");
                Exchange exchange = HTTP_CLIENT.execute(request, PeppolBusinessCardReader::exchange);
                if (exchange.body() != null) {
                    return parse(exchange.body());
                }
                if (exchange.location() == null || redirects == MAX_REDIRECTS) {
                    return List.of();
                }
                URI next = current.resolve(exchange.location());
                if (!sameHostHttps(origin, next)) {
                    return List.of();
                }
                current = next;
            }
            return List.of();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    static Exchange exchange(ClassicHttpResponse response) throws IOException {
        int status = response.getCode();
        if (isRedirect(status)) {
            Header location = response.getFirstHeader("Location");
            return location == null ? Exchange.NONE : new Exchange(location.getValue(), null);
        }
        HttpEntity entity = response.getEntity();
        if (status != 200 || entity == null) {
            return Exchange.NONE;
        }
        try (InputStream body = new InterruptibleInputStream(
            entity.getContent(), REQUEST_TIMEOUT, () -> false)) {
            byte[] xml = body.readNBytes(MAX_RESPONSE_BYTES + 1);
            return xml.length > MAX_RESPONSE_BYTES ? Exchange.NONE : new Exchange(null, xml);
        }
    }

    static boolean sameHostHttps(URI origin, URI target) {
        return origin != null && target != null
            && isHttps(origin)
            && isHttps(target)
            && origin.getHost() != null
            && origin.getHost().equalsIgnoreCase(target.getHost())
            && effectivePort(origin) == effectivePort(target);
    }

    private static boolean isHttps(URI uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
    }

    private static int effectivePort(URI uri) {
        return uri.getPort() < 0 ? 443 : uri.getPort();
    }

    private static boolean isRedirect(int statusCode) {
        return statusCode == 301 || statusCode == 302 || statusCode == 303
            || statusCode == 307 || statusCode == 308;
    }

    static List<PeppolBusinessEntity> parse(byte[] xml) {
        if (xml == null || xml.length == 0 || xml.length > MAX_RESPONSE_BYTES) {
            return List.of();
        }
        var document = XmlSupport.parse(xml);
        var entityNodes = document.getElementsByTagNameNS("*", "BusinessEntity");
        List<PeppolBusinessEntity> entities = new ArrayList<>(entityNodes.getLength());
        for (int i = 0; i < entityNodes.getLength(); i++) {
            if (!(entityNodes.item(i) instanceof Element entity)) {
                continue;
            }
            List<PeppolBusinessName> names = childElements(entity, "Name").stream()
                .map(name -> new PeppolBusinessName(name.getAttribute("language"), name.getTextContent()))
                .filter(name -> !name.value().isBlank())
                .toList();
            entities.add(new PeppolBusinessEntity(
                names,
                childText(entity, "CountryCode"),
                parseDate(entity.getAttribute("registrationDate"))));
        }
        return List.copyOf(entities);
    }

    private static List<Element> childElements(Element parent, String localName) {
        List<Element> elements = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && localName.equals(element.getLocalName())) {
                elements.add(element);
            }
        }
        return elements;
    }

    private static String childText(Element parent, String localName) {
        return childElements(parent, localName).stream()
            .findFirst()
            .map(Element::getTextContent)
            .map(String::trim)
            .orElse("");
    }

    private static LocalDate parseDate(String value) {
        try {
            return value == null || value.isBlank() ? null : LocalDate.parse(value.trim());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String trailingSlash(String value) {
        return value.endsWith("/") ? value : value + "/";
    }
}

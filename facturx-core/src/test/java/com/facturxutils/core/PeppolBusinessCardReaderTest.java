package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.time.LocalDate;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.Test;

class PeppolBusinessCardReaderTest {
    @Test
    void acceptsOnlySameHostHttpsRedirects() {
        URI origin = URI.create("https://smp.example.test/businesscard/id");

        assertTrue(PeppolBusinessCardReader.sameHostHttps(
            origin, URI.create("https://SMP.example.test/businesscard/id-2")));
        assertTrue(PeppolBusinessCardReader.sameHostHttps(
            origin, URI.create("https://smp.example.test/other")));
        assertFalse(PeppolBusinessCardReader.sameHostHttps(
            origin, URI.create("http://smp.example.test/businesscard/id")));
        assertFalse(PeppolBusinessCardReader.sameHostHttps(
            origin, URI.create("https://other.example.test/businesscard/id")));
        assertFalse(PeppolBusinessCardReader.sameHostHttps(
            origin, URI.create("https://smp.example.test:8443/businesscard/id")));
    }

    @Test
    void parsesBusinessCardEntitiesAndLocalizedNames() {
        var entities = PeppolBusinessCardReader.parse(xml("""
            <BusinessCard xmlns="http://www.peppol.eu/schema/pd/businesscard/20180621/">
              <BusinessEntity registrationDate="2026-01-07">
                <Name language="en">Self-billing 02</Name>
                <Name language="nl">Zelf-facturatie 02</Name>
                <CountryCode>be</CountryCode>
              </BusinessEntity>
            </BusinessCard>
            """));

        assertEquals(1, entities.size());
        assertEquals(LocalDate.of(2026, 1, 7), entities.getFirst().registrationDate());
        assertEquals("be", entities.getFirst().countryCode());
        assertEquals(new PeppolBusinessName("en", "Self-billing 02"), entities.getFirst().names().getFirst());
    }

    @Test
    void toleratesMissingAndMalformedOptionalValues() {
        var entities = PeppolBusinessCardReader.parse(xml("""
            <BusinessCard xmlns="urn:test">
              <BusinessEntity registrationDate="not-a-date">
                <Name>Example</Name>
              </BusinessEntity>
            </BusinessCard>
            """));

        assertEquals(1, entities.size());
        assertNull(entities.getFirst().registrationDate());
        assertEquals("", entities.getFirst().countryCode());
    }

    @Test
    void readsBoundedBodiesAndReportsRedirectTargetsWithoutFollowingThem() throws Exception {
        BasicClassicHttpResponse ok = new BasicClassicHttpResponse(200);
        ok.setEntity(new ByteArrayEntity(xml("<BusinessCard/>"), ContentType.APPLICATION_XML));
        assertArrayEquals(xml("<BusinessCard/>"), PeppolBusinessCardReader.exchange(ok).body());

        BasicClassicHttpResponse redirect = new BasicClassicHttpResponse(302);
        redirect.setHeader("Location", "/businesscard/moved");
        PeppolBusinessCardReader.Exchange moved = PeppolBusinessCardReader.exchange(redirect);
        assertEquals("/businesscard/moved", moved.location());
        assertNull(moved.body());

        assertNull(PeppolBusinessCardReader.exchange(new BasicClassicHttpResponse(301)).location(),
            "a redirect without a target ends the fetch");

        BasicClassicHttpResponse oversized = new BasicClassicHttpResponse(200);
        oversized.setEntity(new ByteArrayEntity(new byte[1024 * 1024 + 1], ContentType.APPLICATION_XML));
        assertNull(PeppolBusinessCardReader.exchange(oversized).body());

        BasicClassicHttpResponse missing = new BasicClassicHttpResponse(404);
        missing.setEntity(new ByteArrayEntity(xml("<BusinessCard/>"), ContentType.APPLICATION_XML));
        PeppolBusinessCardReader.Exchange notFound = PeppolBusinessCardReader.exchange(missing);
        assertNull(notFound.body());
        assertNull(notFound.location());
    }

    private static byte[] xml(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}

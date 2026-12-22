package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.PeppolDiscoveryDetails;
import com.facturxutils.core.PeppolEndpointDetails;
import com.facturxutils.core.PeppolSmpCertificate;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;

class PeppolDocumentPresentationTest {
    @Test
    void genericDocumentNamesUseTheUiLanguageAndPreserveTheProfile() {
        assertEquals(Messages.text("document.other"), PeppolDocumentPresentation.localizedName("Other document"));
        assertEquals(Messages.text("document.ubl.invoice") + " — Example",
            PeppolDocumentPresentation.localizedName("UBL Invoice — Example"));
        assertEquals("XRechnung UBL Invoice V3.0", PeppolDocumentPresentation.localizedName("XRechnung UBL Invoice V3.0"));
    }

    @Test
    void groupsExactDocumentTypesInPublishedOrderAndRetainsAllEndpoints() {
        String first = "busdox-docid-qns::urn:example:invoice";
        String second = "busdox-docid-qns::urn:example:credit-note";
        PeppolEndpointDetails firstEndpoint = endpoint(first, "cenbii-procid-ubl::billing");
        PeppolEndpointDetails secondEndpoint = endpoint(first, "cenbii-procid-ubl::self-billing");
        PeppolEndpointDetails extraEndpoint = endpoint(second, "cenbii-procid-ubl::billing");

        List<PeppolDocumentPresentation.DocumentGroup> groups = PeppolDocumentPresentation.group(
            new PeppolDiscoveryDetails(first, "https://smp.example.test",
                List.of(first, second), List.of(firstEndpoint, secondEndpoint, extraEndpoint)));

        assertEquals(List.of(first, second), groups.stream()
            .map(PeppolDocumentPresentation.DocumentGroup::documentType)
            .toList());
        assertEquals(List.of(firstEndpoint, secondEndpoint), groups.getFirst().endpoints());
        assertEquals(List.of(extraEndpoint), groups.get(1).endpoints());
        assertEquals(List.of(
            new PeppolDocumentPresentation.ProcessGroup(
                "cenbii-procid-ubl::billing", List.of(firstEndpoint)),
            new PeppolDocumentPresentation.ProcessGroup(
                "cenbii-procid-ubl::self-billing", List.of(secondEndpoint))),
            groups.getFirst().processGroups());
    }

    @Test
    void addsEndpointDocumentTypesThatAreNotInPublishedTypeList() {
        String endpointDocumentType = "busdox-docid-qns::urn:example:invoice";
        PeppolDocumentPresentation.DocumentGroup group = PeppolDocumentPresentation.group(
            new PeppolDiscoveryDetails("", "", List.of(), List.of(endpoint(endpointDocumentType, "")))
        ).getFirst();

        assertEquals(endpointDocumentType, group.documentType());
        assertEquals(1, group.endpoints().size());
    }

    @Test
    void splitsOnlyTheOuterSchemeSeparator() {
        PeppolDocumentPresentation.IdentifierParts parts = PeppolDocumentPresentation.splitIdentifier(
            "busdox-docid-qns::urn:example:Invoice::Invoice##urn:profile::2.1");

        assertEquals("busdox-docid-qns", parts.scheme());
        assertEquals("urn:example:Invoice::Invoice##urn:profile::2.1", parts.value());
        assertTrue(PeppolDocumentPresentation.splitIdentifier("malformed").scheme().isBlank());
    }

    @Test
    void selectsActiveBeforeFutureAndFutureBeforeOtherInactiveEndpoint() {
        Instant checkedAt = Instant.parse("2026-08-20T00:00:00Z");
        PeppolEndpointDetails laterFuture = endpointWithDates(
            "future-later", checkedAt.plusSeconds(86_400L * 3), null, false);
        PeppolEndpointDetails earliestFuture = endpointWithDates(
            "future-earliest", checkedAt.plusSeconds(86_400L), null, false);
        PeppolEndpointDetails expired = endpointWithDates(
            "expired", checkedAt.minusSeconds(86_400L * 3), checkedAt.minusSeconds(1), false);
        PeppolEndpointDetails active = endpointWithDates(
            "active", checkedAt.minusSeconds(86_400L), null, true);

        assertSame(active, PeppolDocumentPresentation.selectEndpoint(
            List.of(laterFuture, earliestFuture, expired, active), checkedAt));
        assertSame(earliestFuture, PeppolDocumentPresentation.selectEndpoint(
            List.of(laterFuture, earliestFuture, expired), checkedAt));
        assertEquals(Messages.text("not.yet.active"),
            PeppolDocumentPresentation.lifecycleStatus(earliestFuture, checkedAt));
        assertEquals(Messages.text("expired"), PeppolDocumentPresentation.lifecycleStatus(expired, checkedAt));
    }

    @Test
    void splitsTheFriendlyNameAtTheFirstDashOnly() {
        assertEquals(new PeppolDocumentPresentation.NameParts("Factur-X PDF + XML",
                "Factur-X 1.0 (D22B) — EN 16931"),
            PeppolDocumentPresentation.splitName(
                "Factur-X PDF + XML — Factur-X 1.0 (D22B) — EN 16931"));
        assertEquals(new PeppolDocumentPresentation.NameParts("UBL Invoice", ""),
            PeppolDocumentPresentation.splitName("UBL Invoice"));
        assertEquals(new PeppolDocumentPresentation.NameParts("", ""),
            PeppolDocumentPresentation.splitName(null));
    }

    @Test
    void wordsTheProcessCount() {
        assertEquals("", PeppolDocumentPresentation.processCountText(0));
        assertEquals(Messages.text("count.process", 1), PeppolDocumentPresentation.processCountText(1));
        assertEquals(Messages.text("count.process", 2), PeppolDocumentPresentation.processCountText(2));
        assertEquals(Messages.text("count.process", 12), PeppolDocumentPresentation.processCountText(12));
    }

    @Test
    void picksTheBestLifecycleStatusAmongEndpoints() {
        Instant checkedAt = Instant.parse("2026-08-20T00:00:00Z");
        PeppolEndpointDetails active = endpointWithDates(
            "active", checkedAt.minusSeconds(86_400L), null, true);
        PeppolEndpointDetails future = endpointWithDates(
            "future", checkedAt.plusSeconds(86_400L), null, false);
        PeppolEndpointDetails inactive = endpointWithDates("inactive", null, null, false);
        PeppolEndpointDetails expired = endpointWithDates(
            "expired", checkedAt.minusSeconds(86_400L * 3), checkedAt.minusSeconds(1), false);

        assertEquals(Messages.text("active"),
            PeppolDocumentPresentation.bestStatus(List.of(expired, future, active), checkedAt));
        assertEquals(Messages.text("not.yet.active"),
            PeppolDocumentPresentation.bestStatus(List.of(expired, future, inactive), checkedAt));
        assertEquals(Messages.text("inactive"),
            PeppolDocumentPresentation.bestStatus(List.of(expired, inactive), checkedAt));
        assertEquals(Messages.text("expired"), PeppolDocumentPresentation.bestStatus(List.of(expired), checkedAt));
        assertEquals("", PeppolDocumentPresentation.bestStatus(List.of(), checkedAt));
    }

    @Test
    void movesOnlyTheDocumentTypeOfThisInvoiceToTheFront() {
        String first = "busdox-docid-qns::urn:example:credit-note";
        String second = "busdox-docid-qns::urn:example:invoice";
        String third = "busdox-docid-qns::urn:example:other";
        List<PeppolDocumentPresentation.DocumentGroup> groups = PeppolDocumentPresentation.group(
            new PeppolDiscoveryDetails(first, "https://smp.example.test", List.of(first, second, third),
                List.of(endpoint(first, "p"), endpoint(second, "p"), endpoint(third, "p"))));

        assertEquals(List.of(second, first, third), PeppolDocumentPresentation
            .thisInvoiceFirst(groups, second).stream()
            .map(PeppolDocumentPresentation.DocumentGroup::documentType).toList());
        assertTrue(PeppolDocumentPresentation.isThisInvoice(groups.get(1), second));
        assertFalse(PeppolDocumentPresentation.isThisInvoice(groups.get(0), second));
        // A looser match, such as another version, is not this invoice.
        assertFalse(PeppolDocumentPresentation.isThisInvoice(groups.get(1),
            "busdox-docid-qns::urn:example:invoice-2"));
    }

    @Test
    void keepsThePublishedOrderWithoutAMatch() {
        String first = "busdox-docid-qns::urn:example:credit-note";
        String second = "busdox-docid-qns::urn:example:invoice";
        List<PeppolDocumentPresentation.DocumentGroup> groups = PeppolDocumentPresentation.group(
            new PeppolDiscoveryDetails(first, "https://smp.example.test", List.of(first, second),
                List.of(endpoint(first, "p"), endpoint(second, "p"))));

        assertEquals(groups, PeppolDocumentPresentation.thisInvoiceFirst(groups, ""));
        assertEquals(groups, PeppolDocumentPresentation.thisInvoiceFirst(groups, null));
        assertEquals(groups, PeppolDocumentPresentation.thisInvoiceFirst(groups,
            "busdox-docid-qns::urn:example:unknown"));
        assertFalse(PeppolDocumentPresentation.isThisInvoice(groups.getFirst(), ""));
    }

    @Test
    void buildsTheAccessibleNameOfARow() {
        assertEquals("UBL Invoice" + Messages.text("document.type"),
            PeppolDocumentPresentation.rowAccessibleText("UBL Invoice", 0, "", false));
        assertEquals("UBL Invoice" + Messages.text("document.type") + ", " + Messages.text("count.process", 1) + ", " + Messages.text("active"),
            PeppolDocumentPresentation.rowAccessibleText("UBL Invoice", 1, Messages.text("active"), false));
        assertEquals("UBL Invoice" + Messages.text("document.type") + ", " + Messages.text("count.process", 2) + ", " + Messages.text("not.yet.active") + Messages.text("this.invoice.suffix"),
            PeppolDocumentPresentation.rowAccessibleText("UBL Invoice", 2, Messages.text("not.yet.active"), true));
        assertEquals("UBL Invoice" + Messages.text("document.type") + Messages.text("this.invoice.suffix"),
            PeppolDocumentPresentation.rowAccessibleText("UBL Invoice", 0, "", true));
    }

    @Test
    void mergesTwoDatesIntoOnePeriodLine() {
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneOffset.UTC);
        Instant from = Instant.parse("2025-03-01T00:00:00Z");
        Instant until = Instant.parse("2027-02-19T23:59:00Z");

        assertEquals("2025-03-01 00:00 – 2027-02-19 23:59",
            PeppolDocumentPresentation.periodText(from, until, format));
        assertEquals(Messages.text("date.from", "2025-03-01 00:00"), PeppolDocumentPresentation.periodText(from, null, format));
        assertEquals(Messages.text("date.until", "2027-02-19 23:59"), PeppolDocumentPresentation.periodText(null, until, format));
        assertEquals("", PeppolDocumentPresentation.periodText(null, null, format));
    }

    @Test
    void hintsWhenTheFirstSigningCertificateExpires() {
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
        PeppolSmpCertificate known = new PeppolSmpCertificate("CN=a", "CN=ca", "1", null,
            Instant.parse("2027-06-30T00:00:00Z"), "RSA", 2048, "SHA256withRSA");
        PeppolSmpCertificate unknown = new PeppolSmpCertificate("CN=b", "CN=ca", "2", null,
            null, "RSA", 2048, "SHA256withRSA");

        assertEquals(Messages.text("valid.until.format", "2027-06-30"),
            PeppolDocumentPresentation.signingCertificateHint(List.of(known, unknown), format));
        assertEquals("", PeppolDocumentPresentation.signingCertificateHint(List.of(unknown, known), format));
        assertEquals("", PeppolDocumentPresentation.signingCertificateHint(List.of(), format));
        assertEquals("", PeppolDocumentPresentation.signingCertificateHint(null, format));
    }

    private PeppolEndpointDetails endpoint(String documentType, String process) {
        return new PeppolEndpointDetails(documentType, process, "", "", "", null, null,
            "", "", "", "", null, null, true);
    }

    private PeppolEndpointDetails endpointWithDates(String url, Instant activeFrom,
        Instant expiresAt, boolean active) {
        return new PeppolEndpointDetails("document", "process", "", url, "", activeFrom,
            expiresAt, "", "", "", "", null, null, active);
    }
}

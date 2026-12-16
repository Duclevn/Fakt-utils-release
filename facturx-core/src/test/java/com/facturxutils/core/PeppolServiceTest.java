package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PeppolServiceTest {
    @Test
    void parsesFreeTextParticipantIdentifiers() {
        PeppolService service = service((id, environment) -> registered());

        assertEquals(new PeppolParticipantId("0225", "152857363"),
            service.parseParticipantId(" 0225:152857363 "));
        assertEquals(new PeppolParticipantId("0225", "152857363"),
            service.parseParticipantId("ISO6523-ACTORID-UPIS::0225:152857363"));
    }

    @Test
    void rejectsMalformedOrIneligibleFreeTextParticipantIdentifiers() {
        PeppolService service = service((id, environment) -> registered());

        assertThrows(FacturxException.class, () -> service.parseParticipantId("152857363"));
        assertThrows(FacturxException.class, () -> service.parseParticipantId("XXXX:152857363"));
        assertThrows(FacturxException.class, () -> service.parseParticipantId("0205:ABC1234"));
        assertThrows(FacturxException.class, () -> service.parseParticipantId("0208:bad:value"));
    }

    @Test
    void extractsCiiSellerAndBuyerElectronicAddresses() {
        PeppolService service = service((id, environment) -> registered());

        var endpoints = service.findEndpoints(xml("""
            <rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:URIUniversalCommunication><ram:URIID schemeID="0088">7300010000001</ram:URIID></ram:URIUniversalCommunication>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:URIUniversalCommunication><ram:URIID schemeID="0208">0105477107</ram:URIID></ram:URIUniversalCommunication>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """));

        assertEquals(PeppolEndpointState.ELIGIBLE, endpoints.get(0).state());
        assertEquals("0088:7300010000001", endpoints.get(0).participantId().displayValue());
        assertEquals(PeppolEndpointState.ELIGIBLE, endpoints.get(1).state());
        assertEquals("0208:0105477107", endpoints.get(1).participantId().displayValue());
    }

    @Test
    void anchorsCiiEndpointsToCanonicalHeaderParties() {
        PeppolService service = service((id, environment) -> registered());

        var endpoints = service.findEndpoints(xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:ext="urn:example:extension">
              <ext:SellerTradeParty>
                <ext:URIUniversalCommunication><ext:URIID schemeID="0088">9999999999999</ext:URIID></ext:URIUniversalCommunication>
              </ext:SellerTradeParty>
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeDelivery>
                  <ram:SellerTradeParty>
                    <ram:URIUniversalCommunication><ram:URIID schemeID="0088">7300099999999</ram:URIID></ram:URIUniversalCommunication>
                  </ram:SellerTradeParty>
                </ram:ApplicableHeaderTradeDelivery>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:URIUniversalCommunication><ram:URIID schemeID="0088">7300010000001</ram:URIID></ram:URIUniversalCommunication>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:URIUniversalCommunication><ram:URIID schemeID="0208">0105477107</ram:URIID></ram:URIUniversalCommunication>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """));

        assertEquals("0088:7300010000001", endpoints.get(0).participantId().displayValue());
        assertEquals("0208:0105477107", endpoints.get(1).participantId().displayValue());
    }

    @Test
    void rejectsOversizedXmlBeforePeppolParsing() {
        byte[] oversizedXml = new byte[(int) FacturxService.MAX_XML_BYTES + 1];
        PeppolService service = service((id, environment) -> registered());

        FacturxException endpointFailure = assertThrows(
            FacturxException.class,
            () -> service.findEndpoints(oversizedXml));
        FacturxException documentTypeFailure = assertThrows(
            FacturxException.class,
            () -> service.determineDocumentTypeIdentifier(oversizedXml));

        assertTrue(endpointFailure.getMessage().contains("10 MiB limit"));
        assertTrue(documentTypeFailure.getMessage().contains("10 MiB limit"));
    }

    @Test
    void extractsUblInvoiceAndCreditNoteEndpoints() {
        PeppolService service = service((id, environment) -> registered());
        String parties = """
            <cac:AccountingSupplierParty><cac:Party><cbc:EndpointID schemeID="0088">7300010000001</cbc:EndpointID></cac:Party></cac:AccountingSupplierParty>
            <cac:AccountingCustomerParty><cac:Party><cbc:EndpointID schemeID="0208">0105477107</cbc:EndpointID></cac:Party></cac:AccountingCustomerParty>
            """;

        for (String root : new String[] {"Invoice", "CreditNote"}) {
            var endpoints = service.findEndpoints(xml("<" + root
                + " xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:" + root + "-2\""
                + " xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\""
                + " xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\">"
                + parties + "</" + root + ">"));
            assertTrue(endpoints.stream().allMatch(PeppolEndpointCandidate::eligible));
        }
    }

    @Test
    void ignoresNamespaceLessUblLookalikes() {
        assertUblLookalikeEndpointsIgnored("");
    }

    @Test
    void ignoresForeignNamespaceUblLookalikes() {
        assertUblLookalikeEndpointsIgnored("urn:example:foreign-ubl");
    }

    @Test
    void doesNotSubstituteContactTaxLegalOrPartyIdentifiers() {
        PeppolService service = service((id, environment) -> registered());
        var endpoints = service.findEndpoints(xml("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2">
              <cac:AccountingSupplierParty><cac:Party>
                <cac:PartyIdentification><cbc:ID schemeID="0208">0105477107</cbc:ID></cac:PartyIdentification>
                <cac:PartyLegalEntity><cbc:CompanyID schemeID="0208">0105477107</cbc:CompanyID></cac:PartyLegalEntity>
                <cac:Contact><cbc:ElectronicMail>billing@example.com</cbc:ElectronicMail></cac:Contact>
              </cac:Party></cac:AccountingSupplierParty>
            </Invoice>
            """));

        assertEquals(PeppolEndpointState.MISSING, endpoints.get(0).state());
        assertEquals(PeppolEndpointState.MISSING, endpoints.get(1).state());
    }

    @Test
    void classifiesEmailMissingInvalidAndNonRegistrableSchemes() {
        PeppolService service = service((id, environment) -> registered());

        assertEquals(PeppolEndpointState.EMAIL, seller(service, "EM", "billing@example.com").state());
        assertEquals(PeppolEndpointState.MISSING_SCHEME, seller(service, null, "0105477107").state());
        assertEquals(PeppolEndpointState.INVALID_SCHEME, seller(service, "XXXX", "0105477107").state());
        assertEquals(PeppolEndpointState.NON_REGISTRABLE, seller(service, "0205", "ABC1234").state());
        assertEquals(PeppolEndpointState.INVALID_VALUE, seller(service, "0208", "bad:value").state());
    }

    @Test
    void anEmptyEndpointIdWithAnActiveSchemeIsMissingInsteadOfFailing() {
        // A blank address used to reach the participant-ID constructor, which threw and stopped
        // the invoice from opening; the user could not fill the address in.
        PeppolService service = service((id, environment) -> registered());

        PeppolEndpointCandidate empty = seller(service, "0088", "");
        assertEquals(PeppolEndpointState.MISSING, empty.state());
        assertEquals(PeppolEndpointState.MISSING, seller(service, "0088", "   ").state());
        assertEquals(false, empty.eligible());
    }

    @Test
    void keepsProductionTestAndErrorsIndependent() {
        PeppolService service = service((id, environment) -> {
            if (environment == PeppolEnvironment.TEST) {
                throw new IllegalStateException("test network unavailable");
            }
            return registered();
        });
        PeppolParticipantId id = new PeppolParticipantId("0208", "0105477107");

        Map<PeppolEnvironment, PeppolLookupResult> results = service.lookupBoth(id);

        assertEquals(PeppolStatus.REGISTERED, results.get(PeppolEnvironment.PRODUCTION).status());
        assertEquals(PeppolBillingCapability.SUPPORTED,
            results.get(PeppolEnvironment.PRODUCTION).billingCapability());
        assertEquals(PeppolStatus.LOOKUP_FAILED, results.get(PeppolEnvironment.TEST).status());
    }

    @Test
    void reportsServiceProviderFailuresWithoutWaitingForTheUiWatchdog() {
        PeppolService service = service((id, environment) -> {
            throw new ServiceConfigurationError("DNS resolver provider is unavailable");
        });

        PeppolLookupResult result = service.lookup(
            new PeppolParticipantId("0225", "152857363"), PeppolEnvironment.TEST);

        assertEquals(PeppolStatus.LOOKUP_FAILED, result.status());
        assertEquals("Peppol lookup failed: DNS resolver provider is unavailable", result.message());
    }

    @Test
    void preservesLookupCancellationInterrupts() {
        AtomicInteger calls = new AtomicInteger();
        PeppolService service = service((id, environment) -> {
            calls.incrementAndGet();
            throw new InterruptedException("lookup cancelled");
        });

        try {
            PeppolLookupResult result = service.lookup(
                new PeppolParticipantId("0225", "152857363"), PeppolEnvironment.TEST);

            assertEquals(PeppolStatus.LOOKUP_FAILED, result.status());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        try {
            service.lookup(new PeppolParticipantId("0225", "152857363"), PeppolEnvironment.TEST);
            assertEquals(2, calls.get(), "an interrupted lookup must not affect the next one");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void reportsLinkageFailuresWithoutWaitingForTheUiWatchdog() {
        PeppolService service = service((id, environment) -> {
            throw new NoClassDefFoundError("org/apache/hc/client5/http/ssl/TlsSocketStrategy");
        });

        PeppolLookupResult result = service.lookup(
            new PeppolParticipantId("0225", "152857363"), PeppolEnvironment.TEST);

        assertEquals(PeppolStatus.LOOKUP_FAILED, result.status());
        assertEquals(
            "Peppol lookup failed: org/apache/hc/client5/http/ssl/TlsSocketStrategy",
            result.message());
    }

    @Test
    void distinguishesNotRegisteredFromRegisteredWithoutBilling() {
        PeppolService service = service((id, environment) -> environment == PeppolEnvironment.PRODUCTION
            ? new PeppolNetworkClient.NetworkResult(false, PeppolBillingCapability.UNKNOWN, "not registered")
            : new PeppolNetworkClient.NetworkResult(true, PeppolBillingCapability.NOT_PUBLISHED, "no billing"));
        PeppolParticipantId id = new PeppolParticipantId("0208", "0105477107");

        Map<PeppolEnvironment, PeppolLookupResult> results = service.lookupBoth(id);

        assertEquals(PeppolStatus.NOT_REGISTERED, results.get(PeppolEnvironment.PRODUCTION).status());
        assertEquals(PeppolStatus.REGISTERED, results.get(PeppolEnvironment.TEST).status());
        assertEquals(PeppolBillingCapability.NOT_PUBLISHED,
            results.get(PeppolEnvironment.TEST).billingCapability());
    }

    @Test
    void preservesStructuredDiscoveryDetails() {
        PeppolEndpointDetails endpoint = new PeppolEndpointDetails(
            "busdox-docid-qns::invoice", "cenbii-procid-ubl::billing", "peppol-transport-as4-v2_0",
            "https://ap.example.test/as4", "Test access point", null, null, "", "", "CN=AP", "CN=CA",
            null, null, true);
        PeppolDiscoveryDetails details = new PeppolDiscoveryDetails(
            "participant.sml.test.tech.peppol.org.", "https://smp.example.test",
            java.util.List.of("busdox-docid-qns::invoice"), java.util.List.of(endpoint));
        PeppolService service = service((id, environment) -> new PeppolNetworkClient.NetworkResult(
            true, PeppolBillingCapability.SUPPORTED, "registered", details));

        PeppolLookupResult result = service.lookup(
            new PeppolParticipantId("0225", "152857363"), PeppolEnvironment.TEST);

        assertEquals(details, result.discoveryDetails());
        assertEquals("https://ap.example.test/as4",
            result.discoveryDetails().billingEndpoints().get(0).endpointUrl());
    }

    @Test
    void defensivelyCopiesSmpSigningCertificateDetails() {
        PeppolSmpCertificate certificate = new PeppolSmpCertificate(
            "CN=SMP", "CN=CA", "42", null, null, "RSA", 2048, "SHA256withRSA (1.2.840.113549.1.1.11)");
        List<PeppolSmpCertificate> source = new ArrayList<>(List.of(certificate));
        PeppolDiscoveryDetails details = new PeppolDiscoveryDetails(
            "sml.example", "https://smp.example", List.of(), List.of(), List.of(), source);

        source.clear();

        assertEquals(List.of(certificate), details.smpSigningCertificates());
        assertThrows(UnsupportedOperationException.class,
            () -> details.smpSigningCertificates().add(certificate));
    }

    @Test
    void determinesAndMatchesTheExactPeppolInvoiceDocumentType() {
        PeppolService service = service((id, environment) -> registered());
        byte[] invoice = xml("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0</cbc:CustomizationID>
            </Invoice>
            """);
        String documentType = service.determineDocumentTypeIdentifier(invoice);
        PeppolLookupResult matching = result(PeppolStatus.REGISTERED, List.of(documentType));
        PeppolLookupResult differentSyntax = result(PeppolStatus.REGISTERED, List.of(
            documentType.replace("::Invoice##", "::CreditNote##")));

        assertTrue(documentType.startsWith(
            "busdox-docid-qns::urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"));
        assertEquals(PeppolInvoiceSupport.SUPPORTED,
            service.invoiceSupport(documentType, List.of(matching), false));
        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED,
            service.invoiceSupport(documentType, List.of(differentSyntax), false));
    }

    @Test
    void derivesTheRequestedProcessFromDddForStandaloneUbl() {
        PeppolService service = service((id, environment) -> registered());
        String process = service.determineProcessIdentifier(xml("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
            </Invoice>
            """));

        assertEquals("cenbii-procid-ubl::urn:fdc:peppol.eu:2017:poacc:billing:01:1.0", process);
    }

    @Test
    void theXmlAnalysisCarriesTheSameProcessAsASeparateRead() {
        PeppolService service = service((id, environment) -> registered());
        byte[] ubl = xml("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
            </Invoice>
            """);
        byte[] cii = xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:BusinessProcessSpecifiedDocumentContextParameter>
                  <ram:ID>S1</ram:ID>
                </ram:BusinessProcessSpecifiedDocumentContextParameter>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """);
        FacturxService facturx = new FacturxService();

        for (byte[] invoice : List.of(ubl, cii)) {
            String process = facturx.analyzeXml(invoice).peppolProcess();
            assertNotEquals("", process);
            assertEquals(service.determineProcessIdentifier(invoice), process);
        }
        assertEquals("", facturx.analyzeXml(xml("<unknown/>")).peppolProcess());
    }

    @Test
    void aBusinessProcessCodeInCiiLeavesTheTransportProcessUnresolved() {
        PeppolService service = service((id, environment) -> registered());
        byte[] cii = xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:BusinessProcessSpecifiedDocumentContextParameter>
                  <ram:ID>S1</ram:ID>
                </ram:BusinessProcessSpecifiedDocumentContextParameter>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """);

        FacturxDocument standaloneCii = new FacturxDocument(
            Path.of("standalone-cii.xml"), InvoiceSourceType.XML, 0, cii, new String(cii),
            InvoiceSummary.empty(), new ValidationReport(), "");
        String documentType = service.determineDocumentTypeIdentifier(standaloneCii);
        String candidateProcess = service.determineProcessIdentifier(cii);
        String selectedProcess = service.determineProcessIdentifier(standaloneCii);
        String allowedProcess = "cenbii-procid-ubl::urn:fdc:peppol.eu:poacc:en16931:any";
        PeppolCompatibility compatibility = service.compatibility(documentType, selectedProcess,
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(endpoint(documentType, allowedProcess, true)))), false);

        assertEquals("cenbii-procid-ubl::S1", candidateProcess);
        assertEquals(candidateProcess, selectedProcess);
        assertTrue(documentType.startsWith("busdox-docid-qns::urn:un:unece:uncefact:data:standard:"
            + "CrossIndustryInvoice:100::CrossIndustryInvoice##"));
        assertEquals(PeppolInvoiceSupport.SUPPORTED, compatibility.documentTypeStatus());
        // S1 is France's business process code, not a Peppol process: the SMP's processes are offered.
        assertEquals(PeppolProcessEndpointSupport.AVAILABLE_REQUIRES_SELECTION,
            compatibility.processEndpointStatus());
        assertEquals("", compatibility.requestedProcess());
        assertEquals(List.of(allowedProcess),
            compatibility.matchingEndpoints().stream().map(PeppolEndpointDetails::process).toList());
        assertTrue(compatibility.processEndpointReason().startsWith(
            "The invoice's business process (BT-23) S1 is not a Peppol transport process."),
            compatibility.processEndpointReason());
    }

    @Test
    void usesTheFacturxPdfTransportTypeInsteadOfItsEmbeddedCiiType() {
        PeppolService service = service((id, environment) -> registered());
        byte[] cii = xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:BuyerTradeParty>
                    <ram:URIUniversalCommunication>
                      <ram:URIID schemeID="0225">366392322</ram:URIID>
                    </ram:URIUniversalCommunication>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """);
        FacturxDocument facturxPdf = new FacturxDocument(
            Path.of("invoice.pdf"), InvoiceSourceType.PDF, 1, cii, new String(cii),
            new InvoiceSummary("", "", "", "", "", "", 0, "", "", "",
                "urn:cen.eu:en16931:2017", "cii", "Factur-X Extended", ""),
            new ValidationReport(), "");

        String documentType = service.determineDocumentTypeIdentifier(facturxPdf);
        String embeddedCiiType = service.determineDocumentTypeIdentifier(cii);

        assertEquals("busdox-docid-qns::urn:peppol:doctype:pdf+xml##"
                + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:Factur-X:1.0::D22B",
            documentType);
        assertNotEquals(embeddedCiiType, documentType);
        assertEquals("", service.determineProcessIdentifier(facturxPdf));
        assertEquals("0225:366392322", service.findEndpoints(cii).get(1).participantId().displayValue());
        assertEquals(PeppolInvoiceSupport.SUPPORTED,
            service.invoiceSupport(documentType,
                List.of(result(PeppolStatus.REGISTERED, List.of(documentType))), false));
        String regulated = "cenbii-procid-ubl::urn:peppol:france:billing:regulated";
        String nonRegulated = "cenbii-procid-ubl::urn:peppol:france:billing:non-regulated";
        PeppolCompatibility unresolved = service.compatibility(documentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType), List.of(
                endpoint(documentType, regulated, true), endpoint(documentType, nonRegulated, true)))), false);
        assertEquals(PeppolProcessEndpointSupport.AVAILABLE_REQUIRES_SELECTION,
            unresolved.processEndpointStatus());
        assertEquals(2, unresolved.matchingEndpoints().size());

        FacturxDocument standaloneXml = new FacturxDocument(
            Path.of("invoice.xml"), InvoiceSourceType.XML, 0, cii, new String(cii),
            facturxPdf.summary(), new ValidationReport(), "");
        assertEquals(embeddedCiiType, service.determineDocumentTypeIdentifier(standaloneXml));

        FacturxDocument unknownHybridPdf = new FacturxDocument(
            Path.of("unknown-hybrid.pdf"), InvoiceSourceType.PDF, 1, cii, new String(cii),
            new InvoiceSummary("", "", "", "", "", "", 0, "", "", "",
                "urn:cen.eu:en16931:2017", "cii", "ZUGFeRD EN 16931", ""),
            new ValidationReport(), "");
        assertEquals("", service.determineDocumentTypeIdentifier(unknownHybridPdf));
    }

    @Test
    void requiresExplicitFranceCtcBuyerRoutingForFacturxPdfTransportType() {
        PeppolService service = service((id, environment) -> registered());
        byte[] nonFranceCii = xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:BuyerTradeParty>
                    <ram:URIUniversalCommunication>
                      <ram:URIID schemeID="0088">7300010000001</ram:URIID>
                    </ram:URIUniversalCommunication>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """);
        FacturxDocument recognizedFacturx = new FacturxDocument(
            Path.of("non-france-facturx.pdf"), InvoiceSourceType.PDF, 1,
            nonFranceCii, new String(nonFranceCii),
            new InvoiceSummary("", "", "", "", "", "", 0, "", "", "",
                "urn:cen.eu:en16931:2017", "cii", "Factur-X Extended", ""),
            new ValidationReport(), "");

        assertEquals("", service.determineDocumentTypeIdentifier(recognizedFacturx));
    }

    @Test
    void doesNotClassifyAnUnrecognizedPdfCiiLabelAsFacturx() {
        PeppolService service = service((id, environment) -> registered());
        byte[] cii = xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """);
        FacturxDocument unrecognizedHybridPdf = new FacturxDocument(
            Path.of("unrecognized-hybrid.pdf"), InvoiceSourceType.PDF, 1, cii, new String(cii),
            new InvoiceSummary("", "", "", "", "", "", 0, "", "", "",
                "urn:cen.eu:en16931:2017", "cii", "Factur-X Unrecognized", ""),
            new ValidationReport(), "");

        assertEquals("", service.determineDocumentTypeIdentifier(unrecognizedHybridPdf));
    }

    @Test
    void matchesExactDocumentTypesCaseSensitivelyBeforeWildcardRules() {
        PeppolService service = service((id, environment) -> registered());
        String dddDocumentType = service.determineDocumentTypeIdentifier(xml("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:peppol:pint:billing-1@jp-1</cbc:CustomizationID>
              <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
            </Invoice>
            """));
        assertTrue(dddDocumentType.startsWith("peppol-doctype-wildcard::"), dddDocumentType);

        // DDD's current PINT code list covers concrete one-level variants. Use
        // A synthetic multi-level Peppol Wildcard Scheme sender below exercises
        // Policy 4.4's root* versus root@country* precedence without weakening
        // production same-scheme matching.
        String documentType = "peppol-doctype-wildcard::"
            + "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
            + "urn:peppol:pint:billing-1@country@sub::2.1";
        String rootWildcard = documentType.replace("billing-1@country@sub", "billing-1*");
        String countryWildcard = documentType.replace("billing-1@country@sub", "billing-1@country*");

        PeppolCompatibility exactWildcard = service.compatibility(documentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(rootWildcard, documentType))), false);
        assertEquals(PeppolDocumentTypeMatchKind.EXACT, exactWildcard.documentTypeMatchKind());
        assertEquals(documentType, exactWildcard.matchedSmpRegistration());

        String busdoxDocumentType = documentType.replace("peppol-doctype-wildcard::", "busdox-docid-qns::");
        PeppolCompatibility exact = service.compatibility(busdoxDocumentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(rootWildcard, busdoxDocumentType))), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, exact.documentTypeStatus());
        assertEquals(PeppolDocumentTypeMatchKind.EXACT, exact.documentTypeMatchKind());
        assertEquals(busdoxDocumentType, exact.matchedSmpRegistration());

        PeppolCompatibility wildcardMatch = service.compatibility(documentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(rootWildcard, countryWildcard))), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, wildcardMatch.documentTypeStatus());
        assertEquals(PeppolDocumentTypeMatchKind.WILDCARD, wildcardMatch.documentTypeMatchKind());
        assertEquals(countryWildcard, wildcardMatch.matchedSmpRegistration());

        String syntaxMismatch = countryWildcard.replace("Invoice-2", "CreditNote-2");
        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED,
            service.invoiceSupport(documentType,
                List.of(result(PeppolStatus.REGISTERED, List.of(syntaxMismatch))), false));
        String versionMismatch = countryWildcard.substring(0, countryWildcard.lastIndexOf("::") + 2) + "9.9";
        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED,
            service.invoiceSupport(documentType,
                List.of(result(PeppolStatus.REGISTERED, List.of(versionMismatch))), false));
        String caseMismatch = countryWildcard.replace("billing-1@country", "Billing-1@country");
        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED,
            service.invoiceSupport(documentType,
                List.of(result(PeppolStatus.REGISTERED, List.of(caseMismatch))), false));
        String schemeMismatch = documentType.replace("peppol-doctype-wildcard::", "busdox-docid-qns::");
        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED,
            service.invoiceSupport(documentType,
                List.of(result(PeppolStatus.REGISTERED, List.of(schemeMismatch))), false));
    }

    @Test
    void separatesDocumentPublicationFromProcessAndActiveEndpointMetadata() {
        PeppolService service = service((id, environment) -> registered());
        String documentType = "busdox-docid-qns::urn:peppol:doctype:pdf+xml##"
            + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:Factur-X:1.0::D22B";
        String regulated = "cenbii-procid-ubl::urn:peppol:france:billing:regulated";
        String nonRegulated = "cenbii-procid-ubl::urn:peppol:france:billing:non-regulated";
        PeppolEndpointDetails activeRegulated = endpoint(documentType, regulated, true);
        PeppolEndpointDetails inactiveRegulated = endpoint(documentType, regulated, false);
        PeppolEndpointDetails activeNonRegulated = endpoint(documentType, nonRegulated, true);

        PeppolCompatibility active = service.compatibility(documentType, regulated,
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(activeRegulated))), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, active.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.SUPPORTED, active.processEndpointStatus());

        PeppolCompatibility caseDifferentProcess = service.compatibility(documentType,
            regulated.replace("regulated", "Regulated"),
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(activeRegulated))), false);
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED,
            caseDifferentProcess.processEndpointStatus());

        PeppolCompatibility paddedProcess = service.compatibility(documentType,
            " " + regulated + " ",
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(activeRegulated))), false);
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED,
            paddedProcess.processEndpointStatus());

        PeppolCompatibility wrongProcess = service.compatibility(documentType,
            "cenbii-procid-ubl::urn:peppol:france:billing:missing",
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(activeRegulated))), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, wrongProcess.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED,
            wrongProcess.processEndpointStatus());
        assertTrue(wrongProcess.processEndpointReason().contains("not an allowed process"));
        assertEquals(1, wrongProcess.matchingEndpoints().size());

        PeppolCompatibility inactive = service.compatibility(documentType, regulated,
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(inactiveRegulated))), false);
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED, inactive.processEndpointStatus());

        PeppolCompatibility unresolvedProcess = service.compatibility(documentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(activeRegulated, activeNonRegulated))), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, unresolvedProcess.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.AVAILABLE_REQUIRES_SELECTION,
            unresolvedProcess.processEndpointStatus());
        assertEquals(2, unresolvedProcess.matchingEndpoints().size());

        PeppolCompatibility missingMetadata = service.compatibility(documentType, regulated,
            List.of(resultWithoutEndpointMetadata(documentType)), false);
        assertEquals(PeppolInvoiceSupport.SUPPORTED, missingMetadata.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.UNKNOWN, missingMetadata.processEndpointStatus());

        PeppolCompatibility nonAs4 = service.compatibility(documentType, regulated,
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(endpoint(documentType, regulated, true, "peppol-transport-as4-v2_1")))), false);
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED, nonAs4.processEndpointStatus());

        PeppolCompatibility fetchedWithoutRows = service.compatibility(documentType, regulated,
            List.of(resultWithMetadataStatuses(documentType, List.of(),
                PeppolEndpointMetadataStatus.FETCHED, Map.of())), false);
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED,
            fetchedWithoutRows.processEndpointStatus());

        PeppolCompatibility unrelatedFailure = service.compatibility(documentType, regulated,
            List.of(resultWithMetadataStatuses(documentType, List.of(activeRegulated),
                PeppolEndpointMetadataStatus.FETCHED,
                Map.of("busdox-docid-qns::unrelated", PeppolEndpointMetadataStatus.FAILED))), false);
        assertEquals(PeppolProcessEndpointSupport.SUPPORTED,
            unrelatedFailure.processEndpointStatus());
    }

    @Test
    void doesNotAuthorizeAnUnrelatedActiveProcessForFacturx() {
        PeppolService service = service((id, environment) -> registered());
        String documentType = "busdox-docid-qns::urn:peppol:doctype:pdf+xml##"
            + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:Factur-X:1.0::D22B";
        String unrelatedProcess = "cenbii-procid-ubl::urn:peppol:bis:billing:unrelated";
        PeppolCompatibility compatibility = service.compatibility(documentType, unrelatedProcess,
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType),
                List.of(endpoint(documentType, unrelatedProcess, true)))), false);

        assertEquals(PeppolInvoiceSupport.SUPPORTED, compatibility.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED, compatibility.processEndpointStatus());
        assertTrue(compatibility.processEndpointReason().contains("not an allowed process"));
        assertTrue(compatibility.matchingEndpoints().isEmpty());
    }

    @Test
    void rejectsAnAbstractInvoiceDocumentTypeEvenWhenItIsAWildcardRegistration() {
        PeppolService service = service((id, environment) -> registered());
        String abstractDocumentType = "peppol-doctype-wildcard::"
            + "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
            + "urn:peppol:pint:billing-1::2.1";

        PeppolCompatibility compatibility = service.compatibility(abstractDocumentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(abstractDocumentType))), false);

        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED, compatibility.documentTypeStatus());
        assertEquals(PeppolProcessEndpointSupport.NOT_SUPPORTED, compatibility.processEndpointStatus());
        assertTrue(compatibility.processEndpointReason().contains("abstract"));
    }

    @Test
    void rejectsRemovedDocumentTypesFromCurrentCompatibilityWhenBundledDefinitionExists() {
        var removed = com.helger.peppolid.peppol.doctype.PredefinedDocumentTypeIdentifierManager
            .getAllDocumentTypeIdentifiers().stream()
            .filter(definition -> definition.getState()
                == com.helger.peppolid.codelist.ECodeListItemState.REMOVED)
            .findFirst();
        assumeTrue(removed.isPresent(), "The bundled eDEC list has no removed test entry.");

        String documentType = removed.get().getScheme() + "::" + removed.get().getValue();
        PeppolService service = service((id, environment) -> registered());
        PeppolCompatibility compatibility = service.compatibility(documentType, "",
            List.of(result(PeppolStatus.REGISTERED, List.of(documentType))), false);

        assertEquals(PeppolInvoiceSupport.NOT_SUPPORTED, compatibility.documentTypeStatus());
        assertTrue(compatibility.processEndpointReason().contains("removed"));
    }

    @Test
    void reportsCheckingAndUnknownInvoiceSupportWithoutFalseNegatives() {
        PeppolService service = service((id, environment) -> registered());
        PeppolLookupResult failed = result(PeppolStatus.LOOKUP_FAILED, List.of());

        assertEquals(PeppolInvoiceSupport.CHECKING,
            service.invoiceSupport("", List.of(), true));
        assertEquals(PeppolInvoiceSupport.UNKNOWN,
            service.invoiceSupport("", List.of(), false));
        assertEquals(PeppolInvoiceSupport.UNKNOWN,
            service.invoiceSupport("busdox-docid-qns::invoice", List.of(failed), false));
        assertEquals(PeppolInvoiceSupport.UNKNOWN,
            service.invoiceSupport("busdox-docid-qns::invoice",
                List.of(result(PeppolStatus.REGISTERED, List.of()), failed), false));
    }

    @Test
    void everyLookupAndRefreshQueriesTheNetworkLive() {
        AtomicInteger calls = new AtomicInteger();
        MutableClock clock = new MutableClock(Instant.parse("2026-07-05T00:00:00Z"));
        PeppolService service = new PeppolService((id, environment) -> {
            calls.incrementAndGet();
            return calls.get() == 1 ? registered()
                : new PeppolNetworkClient.NetworkResult(false, PeppolBillingCapability.UNKNOWN, "not registered");
        }, clock);
        PeppolParticipantId id = new PeppolParticipantId("0208", "0105477107");

        PeppolLookupResult first = service.lookup(id, PeppolEnvironment.PRODUCTION);
        clock.instant = clock.instant.plusSeconds(1);
        PeppolLookupResult second = service.lookup(id, PeppolEnvironment.PRODUCTION);
        service.refresh(id, PeppolEnvironment.PRODUCTION);

        assertEquals(3, calls.get(), "lookups must never be answered from a cache");
        assertEquals(PeppolStatus.REGISTERED, first.status());
        assertEquals(PeppolStatus.NOT_REGISTERED, second.status(),
            "a registration change must be visible on the next lookup");
        assertEquals(Instant.parse("2026-07-05T00:00:01Z"), second.checkedAt());
    }

    private static PeppolEndpointCandidate seller(PeppolService service, String scheme, String value) {
        String attribute = scheme == null ? "" : " schemeID=\"" + scheme + "\"";
        return service.findEndpoints(xml("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty><ram:URIUniversalCommunication><ram:URIID%s>%s</ram:URIID></ram:URIUniversalCommunication></ram:SellerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """.formatted(attribute, value))).get(0);
    }

    private static void assertUblLookalikeEndpointsIgnored(String rootNamespace) {
        PeppolService service = service((id, environment) -> registered());
        String namespace = rootNamespace.isBlank() ? "" : " xmlns=\"" + rootNamespace + "\"";
        String parties = """
            <cac:AccountingSupplierParty><cac:Party>
              <cbc:EndpointID schemeID="0088">7300010000001</cbc:EndpointID>
            </cac:Party></cac:AccountingSupplierParty>
            <cac:AccountingCustomerParty><cac:Party>
              <cbc:EndpointID schemeID="0208">0105477107</cbc:EndpointID>
            </cac:Party></cac:AccountingCustomerParty>
            """;

        for (String root : new String[] {"Invoice", "CreditNote"}) {
            var endpoints = service.findEndpoints(xml(("<" + root + namespace
                + " xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\""
                + " xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\">"
                + parties + "</" + root + ">")));
            assertEquals(PeppolEndpointState.MISSING, endpoints.get(0).state());
            assertEquals(PeppolEndpointState.MISSING, endpoints.get(1).state());
        }
    }

    private static PeppolService service(PeppolNetworkClient client) {
        return new PeppolService(client, Clock.fixed(Instant.parse("2026-07-05T00:00:00Z"), ZoneId.of("UTC")));
    }

    private static PeppolNetworkClient.NetworkResult registered() {
        return new PeppolNetworkClient.NetworkResult(true, PeppolBillingCapability.SUPPORTED, "registered");
    }

    private static PeppolLookupResult result(PeppolStatus status, List<String> documentTypes) {
        return new PeppolLookupResult(
            PeppolEnvironment.PRODUCTION,
            status,
            PeppolBillingCapability.UNKNOWN,
            Instant.parse("2026-07-05T00:00:00Z"),
            "",
            new PeppolDiscoveryDetails("sml.example", "https://smp.example", documentTypes, List.of()));
    }

    private static PeppolLookupResult result(PeppolStatus status, List<String> documentTypes,
        List<PeppolEndpointDetails> endpoints) {
        return new PeppolLookupResult(
            PeppolEnvironment.TEST,
            status,
            PeppolBillingCapability.UNKNOWN,
            Instant.parse("2026-07-05T00:00:00Z"),
            "",
            new PeppolDiscoveryDetails("sml.example", "https://smp.example", documentTypes,
                endpoints, List.of(), List.of(), Map.of()));
    }

    private static PeppolLookupResult resultWithMetadataStatuses(String documentType,
        List<PeppolEndpointDetails> endpoints, PeppolEndpointMetadataStatus status,
        Map<String, PeppolEndpointMetadataStatus> additionalStatuses) {
        Map<String, PeppolEndpointMetadataStatus> statuses = new java.util.LinkedHashMap<>();
        statuses.put(documentType, status);
        statuses.putAll(additionalStatuses);
        return new PeppolLookupResult(
            PeppolEnvironment.TEST,
            PeppolStatus.REGISTERED,
            PeppolBillingCapability.UNKNOWN,
            Instant.parse("2026-07-05T00:00:00Z"),
            "",
            new PeppolDiscoveryDetails("sml.example", "https://smp.example", List.of(documentType),
                endpoints, List.of(), List.of(), statuses));
    }

    private static PeppolLookupResult resultWithoutEndpointMetadata(String documentType) {
        return new PeppolLookupResult(
            PeppolEnvironment.TEST,
            PeppolStatus.REGISTERED,
            PeppolBillingCapability.UNKNOWN,
            Instant.parse("2026-07-05T00:00:00Z"),
            "",
            new PeppolDiscoveryDetails("sml.example", "https://smp.example", List.of(documentType),
                List.of(), List.of(), List.of(), Map.of()));
    }

    private static PeppolEndpointDetails endpoint(String documentType, String process, boolean active) {
        return endpoint(documentType, process, active, "peppol-transport-as4-v2_0");
    }

    private static PeppolEndpointDetails endpoint(String documentType, String process, boolean active,
        String transport) {
        return new PeppolEndpointDetails(documentType, process, transport,
            "https://ap.example.test/as4", "Synthetic active endpoint", null, null, "", "",
            "", "", null, null, active);
    }

    private static byte[] xml(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}

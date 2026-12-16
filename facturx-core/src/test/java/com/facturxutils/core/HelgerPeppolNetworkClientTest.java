package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helger.peppol.security.PeppolTrustStores;
import com.helger.peppolid.IDocumentTypeIdentifier;
import com.helger.peppolid.factory.PeppolIdentifierFactory;
import com.helger.xsds.peppol.id1.DocumentIdentifierType;
import com.helger.xsds.peppol.id1.ProcessIdentifierType;
import com.helger.xsds.peppol.smp1.EndpointType;
import com.helger.xsds.peppol.smp1.ProcessListType;
import com.helger.xsds.peppol.smp1.ProcessType;
import com.helger.xsds.peppol.smp1.ServiceEndpointList;
import com.helger.xsds.peppol.smp1.ServiceInformationType;
import com.helger.xsds.peppol.smp1.ServiceMetadataType;
import com.helger.xsds.peppol.smp1.SignedServiceMetadataType;
import com.helger.xsds.xmldsig.KeyInfoType;
import com.helger.xsds.xmldsig.ObjectFactory;
import com.helger.xsds.xmldsig.SignatureType;
import com.helger.xsds.xmldsig.X509DataType;
import java.security.cert.X509Certificate;
import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class HelgerPeppolNetworkClientTest {
    private static final LocalDateTime CHECKED_AT = LocalDateTime.of(2026, 8, 8, 12, 0);

    @Test
    void facturxMetadataFailureMakesBillingCapabilityUnknown() throws Exception {
        IDocumentTypeIdentifier publishedFranceType = documentType(
            "urn:peppol:doctype:pdf+xml##urn:cen.eu:en16931:2017#conformant#"
                + "urn:peppol:france:billing:Factur-X:1.0::D22B");
        IDocumentTypeIdentifier billingInvoiceType = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1");
        List<IDocumentTypeIdentifier> fetched = new CopyOnWriteArrayList<>();

        HelgerPeppolNetworkClient.MetadataCollection result =
            collectParallel(
                List.of(publishedFranceType, billingInvoiceType),
                documentType -> {
                    fetched.add(documentType);
                    if (documentType.equals(publishedFranceType)) {
                        throw new IllegalStateException("Factur-X metadata unavailable");
                    }
                    return null;
                });

        assertEquals(2, fetched.size());
        assertTrue(fetched.containsAll(List.of(publishedFranceType, billingInvoiceType)));
        assertTrue(result.metadataFailed());
        assertFalse(result.activeBillingEndpoint());
    }

    @Test
    void billingMetadataFailureIsRetainedForUnknownCapability() throws Exception {
        IDocumentTypeIdentifier publishedFranceType = documentType(
            "urn:peppol:doctype:pdf+xml##urn:cen.eu:en16931:2017#conformant#"
                + "urn:peppol:france:billing:Factur-X:1.0::D22B");
        IDocumentTypeIdentifier billingInvoiceType = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1");

        HelgerPeppolNetworkClient.MetadataCollection result =
            collectParallel(
                List.of(publishedFranceType, billingInvoiceType),
                documentType -> {
                    if (documentType.equals(billingInvoiceType)) {
                        throw new IllegalStateException("billing metadata unavailable");
                    }
                    return null;
                });

        assertTrue(result.metadataFailed());
    }

    @Test
    void identifiesOnlyInvoiceProfilesAsBillingDocuments() {
        IDocumentTypeIdentifier billingInvoice = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1");
        IDocumentTypeIdentifier franceFacturx = documentType(
            "urn:peppol:doctype:pdf+xml##urn:cen.eu:en16931:2017#conformant#"
                + "urn:peppol:france:billing:Factur-X:1.0::D22B");
        IDocumentTypeIdentifier response = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2::ApplicationResponse##"
                + "urn:fdc:peppol.eu:2017:poacc:mlr:3.0::3.0");

        assertTrue(HelgerPeppolNetworkClient.isBillingInvoice(billingInvoice));
        assertTrue(HelgerPeppolNetworkClient.isBillingInvoice(franceFacturx));
        assertFalse(HelgerPeppolNetworkClient.isBillingInvoice(response));
    }

    @Test
    void aPintReceiverHasAnActiveBillingEndpoint() throws Exception {
        // PINT Japan: the wildcard registration the code list keeps active, with the PINT process.
        IDocumentTypeIdentifier pint = PeppolIdentifierFactory.INSTANCE.createDocumentTypeIdentifier(
            "peppol-doctype-wildcard",
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##urn:peppol:pint:billing-1@jp-1::2.1");
        SignedServiceMetadataType metadata = metadataWithEndpoint(pint,
            "cenbii-procid-ubl", "urn:peppol:bis:billing", "peppol-transport-as4-v2_0");

        HelgerPeppolNetworkClient.MetadataCollection result =
            collectParallel(List.of(pint), documentType -> metadata);

        assertTrue(HelgerPeppolNetworkClient.isBillingInvoice(pint));
        assertTrue(result.activeBillingEndpoint());
    }

    @Test
    void aProcessTheDocumentTypeDoesNotAllowIsNoBillingEndpoint() throws Exception {
        IDocumentTypeIdentifier bis = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1");
        SignedServiceMetadataType metadata = metadataWithEndpoint(bis,
            "cenbii-procid-ubl", "urn:peppol:bis:billing:unrelated", "peppol-transport-as4-v2_0");

        assertFalse(collectParallel(List.of(bis), documentType -> metadata).activeBillingEndpoint());
        SignedServiceMetadataType billing = metadataWithEndpoint(bis,
            "cenbii-procid-ubl", "urn:fdc:peppol.eu:2017:poacc:billing:01:1.0", "peppol-transport-as4-v2_0");
        assertTrue(collectParallel(List.of(bis), documentType -> billing).activeBillingEndpoint());
    }

    @Test
    void unrelatedActiveFacturxProcessDoesNotCountAsBillingCapability() {
        IDocumentTypeIdentifier facturx = documentType(
            "urn:peppol:doctype:pdf+xml##urn:cen.eu:en16931:2017#conformant#"
                + "urn:peppol:france:billing:Factur-X:1.0::D22B");

        SignedServiceMetadataType metadata = metadataWithEndpoint(facturx,
            "cenbii-procid-ubl", "urn:peppol:bis:billing:unrelated",
            "peppol-transport-as4-v2_0");

        assertFalse(HelgerPeppolNetworkClient.hasAnyActiveEndpoint(facturx, metadata, CHECKED_AT));
    }

    @Test
    void fetchesMetadataWithAtMostThreeConcurrentRequests() throws Exception {
        List<IDocumentTypeIdentifier> documentTypes = List.of(
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"));
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            HelgerPeppolNetworkClient.MetadataCollection result =
                HelgerPeppolNetworkClient.collectDocumentMetadataParallel(
                    documentTypes,
                    ignored -> {
                        int concurrent = active.incrementAndGet();
                        maximum.accumulateAndGet(concurrent, Math::max);
                        try {
                            Thread.sleep(40);
                            return null;
                        } finally {
                            active.decrementAndGet();
                        }
                    },
                    CHECKED_AT,
                    executor);

            assertTrue(result.endpoints().isEmpty());
            assertFalse(result.metadataFailed());
            assertTrue(maximum.get() <= 3, "metadata request concurrency exceeded the bound");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void capsMetadataRequestsAndPrioritizesBillingDocumentTypes() throws Exception {
        IDocumentTypeIdentifier billingDocument = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1");
        List<IDocumentTypeIdentifier> documentTypes = new ArrayList<>();
        for (int index = 0; index < HelgerPeppolNetworkClient.MAX_METADATA_DOCUMENT_TYPES; index++) {
            documentTypes.add(documentType(
                "urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2::ApplicationResponse##"
                    + "urn:fdc:peppol.eu:2017:poacc:mlr:3.0::" + index));
        }
        documentTypes.add(billingDocument);
        List<IDocumentTypeIdentifier> fetched = new ArrayList<>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            HelgerPeppolNetworkClient.MetadataCollection result =
                HelgerPeppolNetworkClient.collectDocumentMetadataParallel(
                    documentTypes,
                    documentType -> {
                        fetched.add(documentType);
                        return null;
                    },
                    CHECKED_AT,
                    executor);

            assertEquals(HelgerPeppolNetworkClient.MAX_METADATA_DOCUMENT_TYPES, fetched.size());
            assertEquals(billingDocument, fetched.getFirst());
            assertEquals(PeppolEndpointMetadataStatus.MISSING,
                result.endpointMetadataStatuses().get(identifierText(billingDocument)));
            assertEquals(1, result.endpointMetadataStatuses().values().stream()
                .filter(PeppolEndpointMetadataStatus.TRUNCATED::equals)
                .count());
            assertEquals(documentTypes.size(), result.endpointMetadataStatuses().size());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void marksAnOmittedBillingDocumentAsTruncatedAndUnverified() throws Exception {
        List<IDocumentTypeIdentifier> documentTypes = new ArrayList<>();
        for (int index = 0; index <= HelgerPeppolNetworkClient.MAX_METADATA_DOCUMENT_TYPES; index++) {
            documentTypes.add(documentType(
                "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                    + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::"
                    + index));
        }
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            HelgerPeppolNetworkClient.MetadataCollection result =
                HelgerPeppolNetworkClient.collectDocumentMetadataParallel(
                    documentTypes, ignored -> null, CHECKED_AT, executor);

            assertEquals(1, result.endpointMetadataStatuses().values().stream()
                .filter(PeppolEndpointMetadataStatus.TRUNCATED::equals)
                .count());
            assertTrue(result.endpointMetadataStatuses().entrySet().stream()
                .anyMatch(entry -> entry.getValue() == PeppolEndpointMetadataStatus.TRUNCATED
                    && documentTypes.stream().anyMatch(documentType ->
                        identifierText(documentType).equals(entry.getKey()))));
            assertTrue(result.metadataFailed(), "an omitted Billing type must not be classified as verified");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void isolatesSocketTimeoutToItsDocumentAndContinuesTheBatch() throws Exception {
        IDocumentTypeIdentifier timedOutDocument = documentType(
            "urn:peppol:doctype:pdf+xml##urn:cen.eu:en16931:2017#conformant#"
                + "urn:peppol:france:billing:Factur-X:1.0::D22B");
        IDocumentTypeIdentifier laterDocument = documentType(
            "urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2::ApplicationResponse##"
                + "urn:fdc:peppol.eu:2017:poacc:mlr:3.0::3.0");
        AtomicInteger fetched = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            HelgerPeppolNetworkClient.MetadataCollection result =
                HelgerPeppolNetworkClient.collectDocumentMetadataParallel(
                    List.of(timedOutDocument, laterDocument),
                    documentType -> {
                        fetched.incrementAndGet();
                        if (documentType.equals(timedOutDocument)) {
                            throw new SocketTimeoutException("SMP response timed out");
                        }
                        return null;
                    },
                    CHECKED_AT,
                    executor);

            assertEquals(2, fetched.get());
            assertTrue(result.metadataFailed());
            assertFalse(result.activeBillingEndpoint());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void extractsEveryEmbeddedSmpSigningCertificateFromValidatedMetadata() throws Exception {
        X509Certificate certificate = PeppolTrustStores.Config2025.CERTIFICATE_PRODUCTION_SMP;

        List<PeppolSmpCertificate> extracted =
            HelgerPeppolNetworkClient.extractSmpSigningCertificates(signedMetadata(certificate));

        assertEquals(1, extracted.size());
        assertEquals(certificate.getSubjectX500Principal().getName(), extracted.getFirst().subject());
        assertEquals(certificate.getIssuerX500Principal().getName(), extracted.getFirst().issuer());
        assertEquals(certificate.getSerialNumber().toString(10), extracted.getFirst().serialNumber());
        assertEquals(certificate.getSigAlgName() + " (" + certificate.getSigAlgOID() + ")",
            extracted.getFirst().signatureAlgorithm());
        assertTrue(extracted.getFirst().publicKeySizeBits() > 0);
    }

    @Test
    void ignoresUnsignedOrMissingSmpSigningCertificates() {
        assertTrue(HelgerPeppolNetworkClient.extractSmpSigningCertificates(null).isEmpty());
        SignedServiceMetadataType unsigned = new SignedServiceMetadataType();
        assertTrue(HelgerPeppolNetworkClient.extractSmpSigningCertificates(unsigned).isEmpty());
    }

    @Test
    void retainsMultipleDistinctSmpSigningCertificates() throws Exception {
        X509Certificate production = PeppolTrustStores.Config2025.CERTIFICATE_PRODUCTION_SMP;
        X509Certificate test = PeppolTrustStores.Config2025.CERTIFICATE_TEST_SMP;

        List<PeppolSmpCertificate> extracted =
            HelgerPeppolNetworkClient.extractSmpSigningCertificates(signedMetadata(production, test));

        assertEquals(2, extracted.size());
        assertEquals(2, extracted.stream().map(PeppolSmpCertificate::serialNumber)
            .distinct().count());
    }

    @Test
    void deduplicatesSmpSigningCertificatesAcrossMetadataResponses() throws Exception {
        X509Certificate certificate = PeppolTrustStores.Config2025.CERTIFICATE_PRODUCTION_SMP;
        SignedServiceMetadataType metadata = signedMetadata(certificate, certificate);
        List<IDocumentTypeIdentifier> documents = List.of(
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"),
            documentType("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.2"));

        HelgerPeppolNetworkClient.MetadataCollection result = collectParallel(
            documents, ignored -> metadata);

        assertEquals(1, result.smpSigningCertificates().size());
        assertEquals(certificate.getSerialNumber().toString(10),
            result.smpSigningCertificates().getFirst().serialNumber());
    }

    private static IDocumentTypeIdentifier documentType(String value) {
        return PeppolIdentifierFactory.INSTANCE.createDocumentTypeIdentifier("busdox-docid-qns", value);
    }

    private static String identifierText(IDocumentTypeIdentifier identifier) {
        return identifier.getScheme() + "::" + identifier.getValue();
    }

    private static SignedServiceMetadataType signedMetadata(X509Certificate... certificates)
        throws Exception {
        X509DataType x509Data = new X509DataType();
        ObjectFactory factory = new ObjectFactory();
        for (X509Certificate certificate : certificates) {
            x509Data.addX509IssuerSerialOrX509SKIOrX509SubjectName(
                factory.createX509DataTypeX509Certificate(certificate.getEncoded()));
        }
        KeyInfoType keyInfo = new KeyInfoType();
        keyInfo.addContent(factory.createX509Data(x509Data));
        SignatureType signature = new SignatureType();
        signature.setKeyInfo(keyInfo);
        SignedServiceMetadataType metadata = new SignedServiceMetadataType();
        metadata.setSignature(signature);
        return metadata;
    }

    private static SignedServiceMetadataType metadataWithEndpoint(IDocumentTypeIdentifier documentType,
        String processScheme, String processValue, String transportProfile) {
        DocumentIdentifierType documentIdentifier = new DocumentIdentifierType();
        documentIdentifier.setScheme(documentType.getScheme());
        documentIdentifier.setValue(documentType.getValue());

        ProcessIdentifierType processIdentifier = new ProcessIdentifierType();
        processIdentifier.setScheme(processScheme);
        processIdentifier.setValue(processValue);
        ProcessType process = new ProcessType();
        process.setProcessIdentifier(processIdentifier);

        EndpointType endpoint = new EndpointType();
        endpoint.setTransportProfile(transportProfile);
        endpoint.setServiceActivationDate(CHECKED_AT.minusDays(1));
        endpoint.setServiceExpirationDate(CHECKED_AT.plusDays(1));
        ServiceEndpointList endpointList = new ServiceEndpointList();
        endpointList.addEndpoint(endpoint);
        process.setServiceEndpointList(endpointList);

        ProcessListType processList = new ProcessListType();
        processList.addProcess(process);
        ServiceInformationType serviceInformation = new ServiceInformationType();
        serviceInformation.setDocumentIdentifier(documentIdentifier);
        serviceInformation.setProcessList(processList);
        ServiceMetadataType serviceMetadata = new ServiceMetadataType();
        serviceMetadata.setServiceInformation(serviceInformation);

        SignedServiceMetadataType metadata = new SignedServiceMetadataType();
        metadata.setServiceMetadata(serviceMetadata);
        return metadata;
    }

    private static HelgerPeppolNetworkClient.MetadataCollection collectParallel(
        List<IDocumentTypeIdentifier> documentTypes,
        HelgerPeppolNetworkClient.MetadataFetcher metadataFetcher) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            return HelgerPeppolNetworkClient.collectDocumentMetadataParallel(
                documentTypes, metadataFetcher, CHECKED_AT, executor);
        } finally {
            executor.shutdownNow();
        }
    }
}

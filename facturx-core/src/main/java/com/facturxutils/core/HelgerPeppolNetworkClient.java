package com.facturxutils.core;

import com.helger.peppol.security.PeppolTrustStores;
import com.helger.peppol.sml.ESML;
import com.helger.peppol.smp.ESMPTransportProfile;
import com.helger.peppolid.IIdentifier;
import com.helger.peppolid.IDocumentTypeIdentifier;
import com.helger.peppolid.IProcessIdentifier;
import com.helger.peppolid.IParticipantIdentifier;
import com.helger.peppolid.factory.PeppolIdentifierFactory;
import com.helger.peppolid.codelist.ECodeListItemState;
import com.helger.peppolid.peppol.doctype.EPredefinedDocumentTypeIdentifier;
import com.helger.peppolid.peppol.doctype.IPeppolPredefinedDocumentTypeIdentifier;
import com.helger.peppolid.peppol.doctype.PredefinedDocumentTypeIdentifierManager;
import com.helger.peppolid.peppol.process.EPredefinedProcessIdentifier;
import com.helger.peppolid.peppol.process.IPeppolPredefinedProcessIdentifier;
import com.helger.peppolid.peppol.process.PredefinedProcessIdentifierManager;
import com.helger.smpclient.peppol.SMPClientReadOnly;
import com.helger.smpclient.url.SMPDNSResolutionException;
import com.helger.xsds.peppol.smp1.ServiceGroupType;
import com.helger.xsds.peppol.smp1.EndpointType;
import com.helger.xsds.peppol.smp1.SignedServiceMetadataType;
import com.helger.xsds.xmldsig.KeyInfoType;
import com.helger.xsds.xmldsig.SignatureType;
import com.helger.xsds.xmldsig.X509DataType;
import jakarta.xml.bind.JAXBElement;
import java.io.ByteArrayInputStream;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.DSAKey;
import java.security.interfaces.ECKey;
import java.security.interfaces.RSAKey;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.hc.core5.util.Timeout;

final class HelgerPeppolNetworkClient implements PeppolNetworkClient {
    private static final Timeout CONNECT_TIMEOUT = Timeout.ofSeconds(5);
    private static final Timeout RESPONSE_TIMEOUT = Timeout.ofSeconds(10);
    private static final int METADATA_FETCH_CONCURRENCY = 3;
    /**
     * A service group can publish an unexpectedly large number of document
     * types. Keep the reusable core bounded while reserving the first slots
     * for the Billing registrations used for capability classification.
     */
    static final int MAX_METADATA_DOCUMENT_TYPES = 64;
    private static final String PEPPOL_AS4_V2_TRANSPORT =
        ESMPTransportProfile.TRANSPORT_PROFILE_PEPPOL_AS4_V2.getID();

    @Override
    public NetworkResult lookup(PeppolParticipantId participantId, PeppolEnvironment environment) throws Exception {
        IParticipantIdentifier identifier = PeppolIdentifierFactory.INSTANCE
            .createParticipantIdentifierWithDefaultScheme(participantId.displayValue());
        if (identifier == null) {
            throw new IllegalArgumentException("Invalid Peppol participant identifier.");
        }

        ESML sml = environment == PeppolEnvironment.PRODUCTION
            ? ESML.PEPPOL_PRODUCTION
            : ESML.PEPPOL_TEST;
        SMPClientReadOnly client;
        try {
            client = new SMPClientReadOnly(new TcpFirstNaptrUrlProvider(), identifier, sml);
        } catch (SMPDNSResolutionException e) {
            if (e.getErrorCode().isParticipantUnknown()) {
                return new NetworkResult(false, PeppolBillingCapability.UNKNOWN,
                    "Participant is not registered in this environment.",
                    new PeppolDiscoveryDetails(sml.getDNSZone(), "", List.of(), List.of()));
            }
            throw e;
        }

        client.setTrustStore(environment == PeppolEnvironment.PRODUCTION
            ? PeppolTrustStores.Config2025.TRUSTSTORE_SMP_PRODUCTION
            : PeppolTrustStores.Config2025.TRUSTSTORE_SMP_TEST);
        // Revocation checking stays on at the library default (CRL, then OCSP, no soft fail). The CRL
        // download points are named inside the SMP's TLS certificates and are plain HTTP, so a lookup
        // also contacts the certificate authority's CRL host (see README.md and docs/guide/privacy.md).
        client.setVerifySignature(true);
        client.setSecureValidation(true);
        client.setFollowSMPRedirects(true);
        client.setXMLSchemaValidation(true);
        client.withHttpClientSettings(settings -> settings
            .setConnectTimeout(CONNECT_TIMEOUT)
            .setResponseTimeout(RESPONSE_TIMEOUT));

        ServiceGroupType serviceGroup = client.getServiceGroupOrNull(identifier);
        String smpUrl = client.getSMPHostURI();
        if (serviceGroup == null) {
            return new NetworkResult(false, PeppolBillingCapability.UNKNOWN,
                "Participant is not registered in this environment.",
                new PeppolDiscoveryDetails(sml.getDNSZone(), smpUrl, List.of(), List.of()));
        }

        List<IDocumentTypeIdentifier> documentTypes = SMPClientReadOnly.getAllDocumentTypes(serviceGroup);
        List<IDocumentTypeIdentifier> orderedDocumentTypes = documentTypes.stream()
            .sorted(Comparator.comparing(HelgerPeppolNetworkClient::identifierText))
            .toList();
        List<String> publishedDocumentTypes = orderedDocumentTypes.stream()
            .map(HelgerPeppolNetworkClient::identifierText)
            .toList();

        // Keep the public billingEndpoints field for compatibility. It carries endpoint
        // metadata for the published document types, Billing first and at most
        // MAX_METADATA_DOCUMENT_TYPES (64) of them, so the desktop lookup can show the
        // same process/AP details as an SMP lookup tool. Fetch these
        // independent resources in a bounded pool: Test participants commonly
        // publish many document types, and serial calls can exceed the desktop
        // watchdog even though each Helger request has a finite response timeout.
        ExecutorService metadataExecutor = Executors.newFixedThreadPool(
            METADATA_FETCH_CONCURRENCY, metadataThreadFactory(environment));
        ExecutorService businessCardExecutor = Executors.newSingleThreadExecutor(
            businessCardThreadFactory(environment));
        try {
            Future<List<PeppolBusinessEntity>> businessCard = businessCardExecutor.submit(
                () -> PeppolBusinessCardReader.fetch(smpUrl, identifier));
            MetadataCollection metadata = collectDocumentMetadataParallel(orderedDocumentTypes,
                documentType -> client.getServiceMetadataOrNull(identifier, documentType, null),
                LocalDateTime.now(), metadataExecutor);
            List<PeppolBusinessEntity> businessEntities = awaitBusinessCard(businessCard);

            PeppolDiscoveryDetails details = new PeppolDiscoveryDetails(
                sml.getDNSZone(), smpUrl, publishedDocumentTypes, metadata.endpoints(), businessEntities,
                metadata.smpSigningCertificates(), metadata.endpointMetadataStatuses());
            if (metadata.activeBillingEndpoint()) {
                return new NetworkResult(true, PeppolBillingCapability.SUPPORTED,
                    "Participant publishes an active Peppol Billing endpoint.", details);
            }
            return new NetworkResult(
                true,
                metadata.metadataFailed()
                    ? PeppolBillingCapability.UNKNOWN : PeppolBillingCapability.NOT_PUBLISHED,
                metadata.metadataFailed()
                    ? "Registered, but some Billing metadata could not be verified."
                    : "Registered, with no active Peppol Billing endpoint published.",
                details);
        } finally {
            shutdownMetadataExecutor(metadataExecutor);
            shutdownMetadataExecutor(businessCardExecutor);
        }
    }

    private static ThreadFactory metadataThreadFactory(PeppolEnvironment environment) {
        String prefix = "peppol-utils-" + environment.name().toLowerCase(Locale.ROOT) + "-metadata-";
        return Thread.ofVirtual().name(prefix, 0).factory();
    }

    private static ThreadFactory businessCardThreadFactory(PeppolEnvironment environment) {
        String prefix = "peppol-utils-" + environment.name().toLowerCase(Locale.ROOT) + "-business-card-";
        return Thread.ofVirtual().name(prefix, 0).factory();
    }

    static List<PeppolBusinessEntity> awaitBusinessCard(
        Future<List<PeppolBusinessEntity>> businessCard) throws InterruptedException {
        try {
            // The card has already been fetching alongside SMP metadata. Do not
            // hold a completed registration result for a slow optional response.
            List<PeppolBusinessEntity> entities = businessCard.get(1, TimeUnit.SECONDS);
            return entities == null ? List.of() : List.copyOf(entities);
        } catch (TimeoutException timeout) {
            businessCard.cancel(true);
            return List.of();
        } catch (ExecutionException | CancellationException ignored) {
            // Business Card data is optional. A failed or malformed card must not
            // change registration or Billing capability classification.
            return List.of();
        }
    }

    private static void shutdownMetadataExecutor(ExecutorService executor) {
        executor.shutdownNow();
        if (Thread.currentThread().isInterrupted()) {
            return;
        }
        try {
            executor.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    /**
     * Fetches metadata concurrently while reducing the result in published
     * document order. The supplied executor is owned by the caller and is not
     * shut down here; an interruption cancels all outstanding calls and is
     * propagated so a desktop timeout can stop the lookup promptly.
     */
    static MetadataCollection collectDocumentMetadataParallel(List<IDocumentTypeIdentifier> documentTypes,
        MetadataFetcher metadataFetcher, LocalDateTime checkedAt, ExecutorService executor)
        throws InterruptedException {
        List<IDocumentTypeIdentifier> selectedDocumentTypes = selectMetadataDocumentTypes(documentTypes);
        List<Future<SignedServiceMetadataType>> futures = new ArrayList<>(selectedDocumentTypes.size());
        try {
            for (IDocumentTypeIdentifier documentType : selectedDocumentTypes) {
                futures.add(executor.submit(() -> metadataFetcher.fetch(documentType)));
            }

            List<PeppolEndpointDetails> endpoints = new ArrayList<>();
            Map<String, PeppolSmpCertificate> smpCertificates = new LinkedHashMap<>();
            Map<String, PeppolEndpointMetadataStatus> endpointMetadataStatuses = new LinkedHashMap<>();
            boolean metadataFailed = false;
            boolean activeBillingEndpoint = false;
            for (int index = 0; index < selectedDocumentTypes.size(); index++) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("Peppol metadata lookup interrupted");
                }
                IDocumentTypeIdentifier documentType = selectedDocumentTypes.get(index);
                String documentTypeText = identifierText(documentType);
                try {
                    SignedServiceMetadataType metadata = futures.get(index).get();
                    if (metadata == null) {
                        endpointMetadataStatuses.put(documentTypeText, PeppolEndpointMetadataStatus.MISSING);
                        continue;
                    }
                    endpointMetadataStatuses.put(documentTypeText, PeppolEndpointMetadataStatus.FETCHED);
                    for (SmpCertificateExtraction certificate : extractSmpSigningCertificatesWithKeys(metadata)) {
                        smpCertificates.putIfAbsent(certificate.fingerprint(), certificate.details());
                    }
                    if (isFacturXDocumentType(documentType)
                        || isBillingInvoice(documentType) && !allowedProcessIdentifiers(documentType).isEmpty()) {
                        // The processes the code list allows for this document type, as the details view
                        // checks them: Peppol BIS, PINT (urn:peppol:bis:billing) and the French processes.
                        activeBillingEndpoint |= hasAnyActiveEndpoint(documentType, metadata, checkedAt);
                    } else if (isBillingInvoice(documentType)) {
                        // A type the code list does not know: the BIS Billing process.
                        activeBillingEndpoint |= SMPClientReadOnly.getEndpointAt(
                            metadata,
                            EPredefinedProcessIdentifier.urn_fdc_peppol_eu_2017_poacc_billing_01_1_0,
                            ESMPTransportProfile.TRANSPORT_PROFILE_PEPPOL_AS4_V2,
                            checkedAt) != null;
                    }
                    collectEndpoints(metadata, endpoints, checkedAt);
                } catch (InterruptedException interrupted) {
                    cancelMetadataFutures(futures);
                    throw interrupted;
                } catch (ExecutionException execution) {
                    if (isInterruptedCause(execution.getCause())) {
                        Thread.currentThread().interrupt();
                        cancelMetadataFutures(futures);
                        throw new InterruptedException("Peppol metadata lookup interrupted");
                    }
                    if (isBillingInvoice(documentType)) {
                        metadataFailed = true;
                    }
                    endpointMetadataStatuses.put(documentTypeText, PeppolEndpointMetadataStatus.FAILED);
                } catch (CancellationException cancelled) {
                    if (Thread.currentThread().isInterrupted()) {
                        cancelMetadataFutures(futures);
                        throw new InterruptedException("Peppol metadata lookup interrupted");
                    }
                    if (isBillingInvoice(documentType)) {
                        metadataFailed = true;
                    }
                    endpointMetadataStatuses.put(documentTypeText, PeppolEndpointMetadataStatus.FAILED);
                } catch (Exception exception) {
                    if (isBillingInvoice(documentType)) {
                        metadataFailed = true;
                    }
                    endpointMetadataStatuses.put(documentTypeText, PeppolEndpointMetadataStatus.FAILED);
                }
            }
            for (IDocumentTypeIdentifier documentType : documentTypes) {
                String documentTypeText = identifierText(documentType);
                endpointMetadataStatuses.putIfAbsent(documentTypeText,
                    PeppolEndpointMetadataStatus.TRUNCATED);
                if (isBillingInvoice(documentType)
                    && endpointMetadataStatuses.get(documentTypeText)
                        == PeppolEndpointMetadataStatus.TRUNCATED) {
                    metadataFailed = true;
                }
            }
            List<PeppolSmpCertificate> orderedCertificates = smpCertificates.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue)
                .toList();
            return new MetadataCollection(endpoints, metadataFailed, activeBillingEndpoint,
                endpointMetadataStatuses, orderedCertificates);
        } finally {
            if (Thread.currentThread().isInterrupted()) {
                for (Future<?> future : futures) {
                    future.cancel(true);
                }
            }
        }
    }

    private static List<IDocumentTypeIdentifier> selectMetadataDocumentTypes(
        List<IDocumentTypeIdentifier> documentTypes) {
        return documentTypes.stream()
            .sorted(Comparator
                .comparing((IDocumentTypeIdentifier documentType) -> !isBillingInvoice(documentType))
                .thenComparing(documentType -> identifierText(documentType)))
            .limit(MAX_METADATA_DOCUMENT_TYPES)
            .toList();
    }

    private static boolean isInterruptedCause(Throwable cause) {
        // SocketTimeoutException is an InterruptedIOException, but it is a
        // normal per-document response timeout and must not abort the batch.
        return cause instanceof InterruptedException;
    }

    private static void cancelMetadataFutures(List<? extends Future<?>> futures) {
        for (Future<?> future : futures) {
            future.cancel(true);
        }
    }

    @FunctionalInterface
    interface MetadataFetcher {
        SignedServiceMetadataType fetch(IDocumentTypeIdentifier documentType) throws Exception;
    }

    record MetadataCollection(List<PeppolEndpointDetails> endpoints, boolean metadataFailed,
        boolean activeBillingEndpoint, Map<String, PeppolEndpointMetadataStatus> endpointMetadataStatuses,
        List<PeppolSmpCertificate> smpSigningCertificates) {
        MetadataCollection(List<PeppolEndpointDetails> endpoints, boolean metadataFailed,
            boolean activeBillingEndpoint) {
            this(endpoints, metadataFailed, activeBillingEndpoint, Map.of(), List.of());
        }

        MetadataCollection(List<PeppolEndpointDetails> endpoints, boolean metadataFailed,
            boolean activeBillingEndpoint, List<PeppolSmpCertificate> smpSigningCertificates) {
            this(endpoints, metadataFailed, activeBillingEndpoint, Map.of(), smpSigningCertificates);
        }

        MetadataCollection {
            endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
            endpointMetadataStatuses = endpointMetadataStatuses == null
                ? Map.of() : Map.copyOf(endpointMetadataStatuses);
            smpSigningCertificates = smpSigningCertificates == null
                ? List.of() : List.copyOf(smpSigningCertificates);
        }
    }

    /**
     * Extracts the X.509 certificates embedded in the validated XMLDSig
     * signature of one SMP service-metadata response.
     *
     * <p>The response handler has already verified the signature before this
     * JAXB object reaches the network client. No TLS peer certificate or AP
     * endpoint certificate is inspected here.</p>
     */
    static List<PeppolSmpCertificate> extractSmpSigningCertificates(
        SignedServiceMetadataType metadata) {
        return extractSmpSigningCertificatesWithKeys(metadata).stream()
            .map(SmpCertificateExtraction::details)
            .toList();
    }

    private static List<SmpCertificateExtraction> extractSmpSigningCertificatesWithKeys(
        SignedServiceMetadataType metadata) {
        if (metadata == null) {
            return List.of();
        }
        SignatureType signature = metadata.getSignature();
        if (signature == null) {
            return List.of();
        }
        KeyInfoType keyInfo = signature.getKeyInfo();
        if (keyInfo == null || keyInfo.getContent() == null) {
            return List.of();
        }

        List<SmpCertificateExtraction> certificates = new ArrayList<>();
        for (Object keyInfoContent : keyInfo.getContent()) {
            X509DataType x509Data = x509Data(keyInfoContent);
            if (x509Data == null || x509Data.getX509IssuerSerialOrX509SKIOrX509SubjectName() == null) {
                continue;
            }
            for (Object x509Content : x509Data.getX509IssuerSerialOrX509SKIOrX509SubjectName()) {
                byte[] encoded = x509CertificateBytes(x509Content);
                if (encoded == null || encoded.length == 0) {
                    continue;
                }
                try {
                    CertificateFactory factory = CertificateFactory.getInstance("X.509");
                    X509Certificate certificate = (X509Certificate) factory.generateCertificate(
                        new ByteArrayInputStream(encoded));
                    certificates.add(new SmpCertificateExtraction(
                        certificateFingerprint(encoded), smpCertificate(certificate)));
                } catch (Exception ignored) {
                    // A signed response can carry non-certificate KeyInfo
                    // entries. Ignore malformed/unsupported entries while
                    // retaining the already validated metadata response.
                }
            }
        }
        return certificates;
    }

    private static X509DataType x509Data(Object value) {
        if (value instanceof JAXBElement<?> element && element.getValue() instanceof X509DataType data) {
            return data;
        }
        return value instanceof X509DataType data ? data : null;
    }

    private static byte[] x509CertificateBytes(Object value) {
        if (value instanceof byte[] encoded) {
            return encoded.clone();
        }
        if (!(value instanceof JAXBElement<?> element)
            || !(element.getValue() instanceof byte[] encoded)
            || element.getName() == null
            || !"X509Certificate".equals(element.getName().getLocalPart())) {
            return null;
        }
        return encoded.clone();
    }

    private static PeppolSmpCertificate smpCertificate(X509Certificate certificate) {
        PublicKey publicKey = certificate.getPublicKey();
        return new PeppolSmpCertificate(
            certificate.getSubjectX500Principal().getName(),
            certificate.getIssuerX500Principal().getName(),
            certificate.getSerialNumber().toString(10),
            certificate.getNotBefore().toInstant(),
            certificate.getNotAfter().toInstant(),
            publicKey == null ? "" : publicKey.getAlgorithm(),
            publicKeySizeBits(publicKey),
            signatureAlgorithm(certificate));
    }

    private static String signatureAlgorithm(X509Certificate certificate) {
        String name = certificate.getSigAlgName();
        String oid = certificate.getSigAlgOID();
        if (name == null || name.isBlank()) {
            return oid == null ? "" : oid;
        }
        if (oid == null || oid.isBlank()) {
            return name;
        }
        return name + " (" + oid + ")";
    }

    private static int publicKeySizeBits(PublicKey publicKey) {
        if (publicKey instanceof RSAKey rsa && rsa.getModulus() != null) {
            return rsa.getModulus().bitLength();
        }
        if (publicKey instanceof DSAKey dsa && dsa.getParams() != null
            && dsa.getParams().getP() != null) {
            return dsa.getParams().getP().bitLength();
        }
        if (publicKey instanceof ECKey ec && ec.getParams() != null
            && ec.getParams().getOrder() != null) {
            return ec.getParams().getOrder().bitLength();
        }
        return 0;
    }

    private static String certificateFingerprint(byte[] encoded) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(encoded));
    }

    private record SmpCertificateExtraction(String fingerprint, PeppolSmpCertificate details) {
    }

    private static void collectEndpoints(SignedServiceMetadataType metadata,
        List<PeppolEndpointDetails> target, LocalDateTime checkedAt) {
        if (metadata.getServiceMetadata() == null
            || metadata.getServiceMetadata().getServiceInformation() == null) {
            return;
        }
        var service = metadata.getServiceMetadata().getServiceInformation();
        String documentType = service.getDocumentIdentifier() == null ? ""
            : identifierText(service.getDocumentIdentifier().getScheme(), service.getDocumentIdentifier().getValue());
        if (service.getProcessList() == null) {
            return;
        }
        for (var process : service.getProcessList().getProcess()) {
            String processId = process.getProcessIdentifier() == null ? ""
                : identifierText(process.getProcessIdentifier().getScheme(), process.getProcessIdentifier().getValue());
            if (process.getServiceEndpointList() == null) {
                continue;
            }
            for (EndpointType endpoint : process.getServiceEndpointList().getEndpoint()) {
                target.add(endpointDetails(documentType, processId, endpoint, checkedAt));
            }
        }
    }

    private static PeppolEndpointDetails endpointDetails(String documentType, String process,
        EndpointType endpoint, LocalDateTime checkedAt) {
        X509Certificate certificate = certificate(endpoint);
        return new PeppolEndpointDetails(
            documentType,
            process,
            endpoint.getTransportProfile(),
            SMPClientReadOnly.getEndpointAddress(endpoint),
            endpoint.getServiceDescription(),
            endpoint.getServiceActivationDate() == null ? null : endpoint.getServiceActivationDate().toInstant(),
            endpoint.getServiceExpirationDate() == null ? null : endpoint.getServiceExpirationDate().toInstant(),
            endpoint.getTechnicalContactUrl(),
            endpoint.getTechnicalInformationUrl(),
            certificate == null ? "" : certificate.getSubjectX500Principal().getName(),
            certificate == null ? "" : certificate.getIssuerX500Principal().getName(),
            certificate == null ? null : certificate.getNotBefore().toInstant(),
            certificate == null ? null : certificate.getNotAfter().toInstant(),
            SMPClientReadOnly.isEndpointValidAt(endpoint, checkedAt));
    }

    private static X509Certificate certificate(EndpointType endpoint) {
        try {
            return SMPClientReadOnly.getEndpointCertificate(endpoint);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String identifierText(IIdentifier identifier) {
        return identifierText(identifier.getScheme(), identifier.getValue());
    }

    private static String identifierText(String scheme, String value) {
        if (scheme == null || scheme.isBlank()) {
            return value == null ? "" : value;
        }
        return scheme + "::" + (value == null ? "" : value);
    }

    static boolean isBillingInvoice(IDocumentTypeIdentifier identifier) {
        String value = identifier.getValue().toLowerCase(Locale.ROOT);
        if (isFacturXDocumentType(identifier)) {
            return true;
        }
        boolean invoiceSyntax = value.contains("::invoice##") || value.contains("::creditnote##")
            || value.contains("::crossindustryinvoice##");
        boolean billingProfile = value.contains("poacc:billing:3.0") || value.contains("pint:billing-1");
        return invoiceSyntax && billingProfile;
    }

    private static boolean isFacturXDocumentType(IDocumentTypeIdentifier identifier) {
        if (identifier == null || identifier.getValue() == null) {
            return false;
        }
        String value = identifier.getValue().toLowerCase(Locale.ROOT);
        return value.contains("urn:peppol:doctype:pdf+xml##")
            && value.contains("urn:peppol:france:billing:factur-x:");
    }

    static boolean hasAnyActiveEndpoint(IDocumentTypeIdentifier documentType,
        SignedServiceMetadataType metadata,
        LocalDateTime checkedAt) {
        List<String> allowedProcesses = allowedProcessIdentifiers(documentType);
        if (allowedProcesses.isEmpty()) {
            return false;
        }
        if (metadata == null || metadata.getServiceMetadata() == null
            || metadata.getServiceMetadata().getServiceInformation() == null
            || metadata.getServiceMetadata().getServiceInformation().getProcessList() == null) {
            return false;
        }
        for (var process : metadata.getServiceMetadata().getServiceInformation().getProcessList().getProcess()) {
            String processId = process.getProcessIdentifier() == null ? ""
                : identifierText(process.getProcessIdentifier().getScheme(),
                    process.getProcessIdentifier().getValue());
            if (!allowedProcesses.contains(processId)) {
                continue;
            }
            if (process.getServiceEndpointList() == null) {
                continue;
            }
            for (EndpointType endpoint : process.getServiceEndpointList().getEndpoint()) {
                if (PEPPOL_AS4_V2_TRANSPORT.equals(endpoint.getTransportProfile())
                    && SMPClientReadOnly.isEndpointValidAt(endpoint, checkedAt)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> allowedProcessIdentifiers(IDocumentTypeIdentifier documentType) {
        if (documentType == null) {
            return List.of();
        }
        IPeppolPredefinedDocumentTypeIdentifier definition =
            PredefinedDocumentTypeIdentifierManager.getDocumentTypeIdentifierOfID(identifierText(documentType));
        if (definition == null || definition.getState() == ECodeListItemState.REMOVED
            || (definition instanceof EPredefinedDocumentTypeIdentifier predefined && predefined.isAbstract())) {
            return List.of();
        }
        return definition.getAllProcessIDs().stream()
            .map(HelgerPeppolNetworkClient::usableProcessIdentifier)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    }

    private static String usableProcessIdentifier(IProcessIdentifier processIdentifier) {
        if (processIdentifier == null) {
            return null;
        }
        String identifier = identifierText(processIdentifier);
        IPeppolPredefinedProcessIdentifier definition =
            PredefinedProcessIdentifierManager.getProcessIdentifierOfID(identifier);
        return definition == null || definition.getState() == ECodeListItemState.REMOVED
            ? null : identifier;
    }
}

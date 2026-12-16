package com.facturxutils.desktop.worker;

import com.facturxutils.core.PeppolBillingCapability;
import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolDiscoveryDetails;
import com.facturxutils.core.PeppolEndpointDetails;
import com.facturxutils.core.PeppolEndpointMetadataStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolSmpCertificate;
import com.facturxutils.core.PeppolStatus;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;

/**
 * Bounded binary request and result files for a batch of Peppol lookups.
 *
 * <p>The request carries only participant identifiers and environments, never
 * invoice content. The worker runs every lookup of one explicit check in one
 * JVM, so the window process never loads the SMP, DNS, HTTP and XML-signature
 * stacks.
 */
public final class WorkerPeppolLookups {
    /** Two parties in two environments, with room for future callers. */
    public static final int MAX_LOOKUPS = 16;
    /** Matches the per-lookup watchdog the window process used before. */
    public static final Duration LOOKUP_TIMEOUT = Duration.ofSeconds(60);
    private static final int REQUEST_MAGIC = 0x50505131;
    private static final int RESULT_MAGIC = 0x50505231;
    private static final int VERSION = 1;
    private static final int MAX_FIELD_BYTES = 64 * 1024;
    private static final int MAX_LIST_ITEMS = 4_096;
    private static final int MAX_RESULT_BYTES = 8 * 1024 * 1024;
    private static final WorkerBinaryCodec CODEC = new WorkerBinaryCodec("Peppol lookup data", MAX_FIELD_BYTES, MAX_LIST_ITEMS);

    private WorkerPeppolLookups() {
    }

    /** One participant in one environment. */
    public record Lookup(PeppolParticipantId participantId, PeppolEnvironment environment) {
        public Lookup {
            Objects.requireNonNull(participantId, "participantId");
            Objects.requireNonNull(environment, "environment");
        }
    }

    public static byte[] encodeRequest(List<Lookup> lookups) throws IOException {
        if (lookups == null || lookups.isEmpty() || lookups.size() > MAX_LOOKUPS) {
            throw new IOException("A Peppol lookup batch needs 1 to " + MAX_LOOKUPS + " lookups.");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(REQUEST_MAGIC);
            output.writeInt(VERSION);
            output.writeInt(lookups.size());
            for (Lookup lookup : lookups) {
                CODEC.writeString(output, lookup.participantId().scheme());
                CODEC.writeString(output, lookup.participantId().value());
                CODEC.writeString(output, lookup.environment().name());
            }
        }
        return bytes.toByteArray();
    }

    static List<Lookup> decodeRequest(byte[] encoded) throws IOException {
        try (DataInputStream input = CODEC.open(encoded, (int) WorkerProtocol.MAX_XML_BYTES)) {
            if (input.readInt() != REQUEST_MAGIC || input.readInt() != VERSION) {
                throw new IOException("Peppol lookup request has an unsupported format.");
            }
            int count = input.readInt();
            if (count < 1 || count > MAX_LOOKUPS) {
                throw new IOException("Peppol lookup request has an invalid lookup count.");
            }
            List<Lookup> lookups = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                String scheme = CODEC.readString(input);
                String value = CODEC.readString(input);
                PeppolEnvironment environment = CODEC.readEnum(input, PeppolEnvironment.class);
                try {
                    lookups.add(new Lookup(new PeppolParticipantId(scheme, value), environment));
                } catch (IllegalArgumentException exception) {
                    throw new IOException("Peppol lookup request contains an invalid participant.", exception);
                }
            }
            CODEC.requireEnd(input);
            return List.copyOf(lookups);
        } catch (EOFException exception) {
            throw new IOException("Peppol lookup request is truncated.", exception);
        }
    }

    /**
     * Run every lookup concurrently. A lookup that outlives its deadline is
     * reported as {@link PeppolStatus#LOOKUP_FAILED}, as the window used to.
     */
    static List<PeppolLookupResult> run(List<Lookup> lookups,
        BiFunction<PeppolParticipantId, PeppolEnvironment, PeppolLookupResult> lookupFunction,
        Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        List<PeppolLookupResult> results = new ArrayList<>(lookups.size());
        // Not try-with-resources: close() would wait for interrupted lookups to
        // unwind. Their virtual threads are daemons and cannot hold the JVM.
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            List<Future<PeppolLookupResult>> futures = new ArrayList<>(lookups.size());
            for (Lookup lookup : lookups) {
                futures.add(executor.submit(
                    () -> lookupFunction.apply(lookup.participantId(), lookup.environment())));
            }
            for (int index = 0; index < lookups.size(); index++) {
                Future<PeppolLookupResult> future = futures.get(index);
                PeppolEnvironment environment = lookups.get(index).environment();
                try {
                    results.add(future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (TimeoutException exception) {
                    future.cancel(true);
                    results.add(failed(environment,
                        "Lookup timed out after " + timeout.toSeconds() + " seconds."));
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    results.add(failed(environment, "Peppol lookup failed: "
                        + Objects.requireNonNullElse(cause.getMessage(), cause.getClass().getSimpleName())));
                }
            }
        } finally {
            executor.shutdownNow();
        }
        return List.copyOf(results);
    }

    public static PeppolLookupResult failed(PeppolEnvironment environment, String message) {
        return new PeppolLookupResult(environment, PeppolStatus.LOOKUP_FAILED,
            PeppolBillingCapability.UNKNOWN, Instant.now(), message);
    }

    static byte[] encodeResults(List<PeppolLookupResult> results) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(RESULT_MAGIC);
            output.writeInt(VERSION);
            CODEC.writeCount(output, results.size());
            for (PeppolLookupResult result : results) {
                writeResult(output, result);
            }
        }
        if (bytes.size() > MAX_RESULT_BYTES) {
            throw new IOException("Peppol lookup results exceed their size limit.");
        }
        return bytes.toByteArray();
    }

    public static List<PeppolLookupResult> decodeResults(byte[] encoded, int expectedCount) throws IOException {
        try (DataInputStream input = CODEC.open(encoded, MAX_RESULT_BYTES)) {
            if (input.readInt() != RESULT_MAGIC || input.readInt() != VERSION) {
                throw new IOException("Peppol lookup results have an unsupported format.");
            }
            int count = CODEC.readCount(input);
            if (count != expectedCount) {
                throw new IOException("Peppol lookup results do not match the request.");
            }
            List<PeppolLookupResult> results = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                results.add(readResult(input));
            }
            CODEC.requireEnd(input);
            return List.copyOf(results);
        } catch (EOFException exception) {
            throw new IOException("Peppol lookup results are truncated.", exception);
        } catch (RuntimeException exception) {
            throw new IOException("Peppol lookup results are invalid.", exception);
        }
    }

    private static void writeResult(DataOutputStream output, PeppolLookupResult result) throws IOException {
        CODEC.writeString(output, result.environment().name());
        CODEC.writeString(output, result.status().name());
        CODEC.writeString(output, result.billingCapability().name());
        CODEC.writeInstant(output, result.checkedAt());
        CODEC.writeString(output, result.message());
        PeppolDiscoveryDetails details = result.discoveryDetails();
        CODEC.writeString(output, details.smlDnsZone());
        CODEC.writeString(output, details.smpUrl());
        CODEC.writeCount(output, details.documentTypes().size());
        for (String documentType : details.documentTypes()) {
            CODEC.writeString(output, documentType);
        }
        CODEC.writeCount(output, details.billingEndpoints().size());
        for (PeppolEndpointDetails endpoint : details.billingEndpoints()) {
            CODEC.writeString(output, endpoint.documentType());
            CODEC.writeString(output, endpoint.process());
            CODEC.writeString(output, endpoint.transportProfile());
            CODEC.writeString(output, endpoint.endpointUrl());
            CODEC.writeString(output, endpoint.serviceDescription());
            CODEC.writeInstant(output, endpoint.serviceActiveFrom());
            CODEC.writeInstant(output, endpoint.serviceExpiresAt());
            CODEC.writeString(output, endpoint.technicalContactUrl());
            CODEC.writeString(output, endpoint.technicalInformationUrl());
            CODEC.writeString(output, endpoint.certificateSubject());
            CODEC.writeString(output, endpoint.certificateIssuer());
            CODEC.writeInstant(output, endpoint.certificateValidFrom());
            CODEC.writeInstant(output, endpoint.certificateValidUntil());
            output.writeBoolean(endpoint.active());
        }
        CODEC.writeCount(output, details.businessEntities().size());
        for (PeppolBusinessEntity entity : details.businessEntities()) {
            CODEC.writeCount(output, entity.names().size());
            for (PeppolBusinessName name : entity.names()) {
                CODEC.writeString(output, name.language());
                CODEC.writeString(output, name.value());
            }
            CODEC.writeString(output, entity.countryCode());
            output.writeBoolean(entity.registrationDate() != null);
            if (entity.registrationDate() != null) {
                output.writeLong(entity.registrationDate().toEpochDay());
            }
        }
        CODEC.writeCount(output, details.smpSigningCertificates().size());
        for (PeppolSmpCertificate certificate : details.smpSigningCertificates()) {
            CODEC.writeString(output, certificate.subject());
            CODEC.writeString(output, certificate.issuer());
            CODEC.writeString(output, certificate.serialNumber());
            CODEC.writeInstant(output, certificate.validFrom());
            CODEC.writeInstant(output, certificate.validUntil());
            CODEC.writeString(output, certificate.publicKeyAlgorithm());
            output.writeInt(certificate.publicKeySizeBits());
            CODEC.writeString(output, certificate.signatureAlgorithm());
        }
        CODEC.writeCount(output, details.endpointMetadataStatuses().size());
        // The record keeps the map unordered; publish it in document-type order.
        for (String documentType : details.endpointMetadataStatuses().keySet().stream().sorted().toList()) {
            CODEC.writeString(output, documentType);
            CODEC.writeString(output, details.endpointMetadataStatuses().get(documentType).name());
        }
    }

    private static PeppolLookupResult readResult(DataInputStream input) throws IOException {
        PeppolEnvironment environment = CODEC.readEnum(input, PeppolEnvironment.class);
        PeppolStatus status = CODEC.readEnum(input, PeppolStatus.class);
        PeppolBillingCapability capability = CODEC.readEnum(input, PeppolBillingCapability.class);
        Instant checkedAt = CODEC.readInstant(input);
        if (checkedAt == null) {
            throw new IOException("Peppol lookup result has no check time.");
        }
        String message = CODEC.readString(input);
        String smlDnsZone = CODEC.readString(input);
        String smpUrl = CODEC.readString(input);
        int documentTypeCount = CODEC.readCount(input);
        List<String> documentTypes = new ArrayList<>(documentTypeCount);
        for (int index = 0; index < documentTypeCount; index++) {
            documentTypes.add(CODEC.readString(input));
        }
        int endpointCount = CODEC.readCount(input);
        List<PeppolEndpointDetails> endpoints = new ArrayList<>(endpointCount);
        for (int index = 0; index < endpointCount; index++) {
            endpoints.add(new PeppolEndpointDetails(
                CODEC.readString(input), CODEC.readString(input), CODEC.readString(input), CODEC.readString(input),
                CODEC.readString(input), CODEC.readInstant(input), CODEC.readInstant(input), CODEC.readString(input),
                CODEC.readString(input), CODEC.readString(input), CODEC.readString(input), CODEC.readInstant(input),
                CODEC.readInstant(input), input.readBoolean()));
        }
        int entityCount = CODEC.readCount(input);
        List<PeppolBusinessEntity> entities = new ArrayList<>(entityCount);
        for (int index = 0; index < entityCount; index++) {
            int nameCount = CODEC.readCount(input);
            List<PeppolBusinessName> names = new ArrayList<>(nameCount);
            for (int nameIndex = 0; nameIndex < nameCount; nameIndex++) {
                names.add(new PeppolBusinessName(CODEC.readString(input), CODEC.readString(input)));
            }
            String countryCode = CODEC.readString(input);
            LocalDate registrationDate = input.readBoolean() ? LocalDate.ofEpochDay(input.readLong()) : null;
            entities.add(new PeppolBusinessEntity(names, countryCode, registrationDate));
        }
        int certificateCount = CODEC.readCount(input);
        List<PeppolSmpCertificate> certificates = new ArrayList<>(certificateCount);
        for (int index = 0; index < certificateCount; index++) {
            certificates.add(new PeppolSmpCertificate(
                CODEC.readString(input), CODEC.readString(input), CODEC.readString(input), CODEC.readInstant(input),
                CODEC.readInstant(input), CODEC.readString(input), input.readInt(), CODEC.readString(input)));
        }
        int statusCount = CODEC.readCount(input);
        Map<String, PeppolEndpointMetadataStatus> statuses = new LinkedHashMap<>();
        for (int index = 0; index < statusCount; index++) {
            statuses.put(CODEC.readString(input), CODEC.readEnum(input, PeppolEndpointMetadataStatus.class));
        }
        return new PeppolLookupResult(environment, status, capability, checkedAt, message,
            new PeppolDiscoveryDetails(smlDnsZone, smpUrl, documentTypes, endpoints, entities,
                certificates, statuses));
    }

}

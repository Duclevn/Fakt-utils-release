package com.facturxutils.core;

import java.util.List;
import java.util.Objects;

/**
 * One participant as the Peppol Directory lists it. Everything here is what the
 * participant's SMP published to the Directory when it was last indexed; it can
 * lag behind the SMP itself, so a live lookup remains the source of truth.
 *
 * @param participantId the participant identifier as the Directory lists it, such
 *     as {@code 0208:0123456789} (without the {@code iso6523-actorid-upis::} prefix)
 * @param documentTypes the listed document types as {@code scheme::value}, in the
 *     Directory's order, at most {@link #MAX_DOCUMENT_TYPES}
 * @param documentTypeCount how many document types the Directory listed, which can
 *     be more than {@code documentTypes} holds
 * @param listsBillingInvoice true when a listed document type is a Peppol Billing
 *     invoice or credit note (the same rule as the live lookup's Billing capability)
 * @param entities the business entities (names and countries), at most {@link #MAX_ENTITIES}
 */
public record PeppolDirectoryMatch(
    String participantId,
    List<String> documentTypes,
    int documentTypeCount,
    boolean listsBillingInvoice,
    List<PeppolBusinessEntity> entities
) {
    public static final int MAX_DOCUMENT_TYPES = 256;
    public static final int MAX_ENTITIES = 16;

    public PeppolDirectoryMatch {
        participantId = Objects.requireNonNullElse(participantId, "").strip();
        documentTypes = documentTypes == null ? List.of() : List.copyOf(documentTypes);
        entities = entities == null ? List.of() : List.copyOf(entities);
        if (documentTypes.size() > MAX_DOCUMENT_TYPES || entities.size() > MAX_ENTITIES) {
            throw new IllegalArgumentException("A Directory match holds too many items.");
        }
        documentTypeCount = Math.max(documentTypeCount, documentTypes.size());
    }

    /** The first listed name, or an empty string when the participant published none. */
    public String displayName() {
        for (PeppolBusinessEntity entity : entities) {
            for (PeppolBusinessName name : entity.names()) {
                if (!name.value().isBlank()) {
                    return name.value();
                }
            }
        }
        return "";
    }

    /** The first listed country code, or an empty string. */
    public String countryCode() {
        for (PeppolBusinessEntity entity : entities) {
            if (!entity.countryCode().isBlank()) {
                return entity.countryCode();
            }
        }
        return "";
    }
}

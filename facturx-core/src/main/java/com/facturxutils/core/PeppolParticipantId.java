package com.facturxutils.core;

import java.util.Locale;
import java.util.Objects;

public record PeppolParticipantId(String scheme, String value) {
    public PeppolParticipantId {
        scheme = Objects.requireNonNull(scheme, "scheme").trim();
        value = Objects.requireNonNull(value, "value").trim();
        if (scheme.isBlank() || value.isBlank()) {
            throw new IllegalArgumentException("Peppol participant scheme and value are required.");
        }
    }

    public String displayValue() {
        return scheme + ":" + value;
    }

    public String normalizedValue() {
        return displayValue().toLowerCase(Locale.ROOT);
    }
}

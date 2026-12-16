package com.facturxutils.core;

import java.util.Objects;

public record PeppolBusinessName(String language, String value) {
    public PeppolBusinessName {
        language = language == null ? "" : language.trim();
        value = Objects.requireNonNullElse(value, "").trim();
    }
}

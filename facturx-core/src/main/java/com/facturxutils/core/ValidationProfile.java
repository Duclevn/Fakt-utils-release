package com.facturxutils.core;

public enum ValidationProfile {
    DEFAULT("Default"),
    FRANCE_CTC("France CTC");

    private final String label;

    ValidationProfile(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

}

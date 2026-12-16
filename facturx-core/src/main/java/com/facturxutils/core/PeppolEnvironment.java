package com.facturxutils.core;

public enum PeppolEnvironment {
    PRODUCTION("Production"),
    TEST("Test");

    private final String label;

    PeppolEnvironment(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

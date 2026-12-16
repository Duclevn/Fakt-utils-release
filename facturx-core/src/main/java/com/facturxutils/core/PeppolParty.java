package com.facturxutils.core;

public enum PeppolParty {
    SELLER("Seller"),
    BUYER("Buyer");

    private final String label;

    PeppolParty(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

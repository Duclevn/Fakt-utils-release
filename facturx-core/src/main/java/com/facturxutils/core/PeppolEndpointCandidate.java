package com.facturxutils.core;

import java.util.Objects;

public record PeppolEndpointCandidate(
    PeppolParty party,
    String address,
    String scheme,
    String schemeName,
    PeppolEndpointState state,
    PeppolParticipantId participantId,
    String message
) {
    public PeppolEndpointCandidate {
        Objects.requireNonNull(party, "party");
        Objects.requireNonNull(state, "state");
        address = address == null ? "" : address;
        scheme = scheme == null ? "" : scheme;
        schemeName = schemeName == null ? "" : schemeName;
        message = message == null ? "" : message;
        if (state == PeppolEndpointState.ELIGIBLE && participantId == null) {
            throw new IllegalArgumentException("An eligible endpoint needs a participant ID.");
        }
    }

    public boolean eligible() {
        return state == PeppolEndpointState.ELIGIBLE;
    }
}

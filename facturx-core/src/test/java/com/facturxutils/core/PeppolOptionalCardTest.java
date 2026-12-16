package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;

class PeppolOptionalCardTest {
    @Test
    void stalledOptionalCardIsCancelledAndOmitted() throws Exception {
        FutureTask<List<PeppolBusinessEntity>> card = new FutureTask<>(List::of);
        assertTrue(HelgerPeppolNetworkClient.awaitBusinessCard(card).isEmpty());
        assertTrue(card.isCancelled());
    }

    @Test
    void completedOptionalCardIsPreserved() throws Exception {
        var entity = new PeppolBusinessEntity(List.of(new PeppolBusinessName("en", "Example")), "FR", null);
        assertEquals(List.of(entity), HelgerPeppolNetworkClient.awaitBusinessCard(
            CompletableFuture.completedFuture(List.of(entity))));
    }
}

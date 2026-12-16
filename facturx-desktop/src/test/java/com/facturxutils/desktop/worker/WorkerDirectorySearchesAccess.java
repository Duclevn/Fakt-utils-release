package com.facturxutils.desktop.worker;

import com.facturxutils.core.PeppolDirectorySearchResult;

import java.io.IOException;
import java.util.List;

/** Test access to the worker's result encoding, as the worker writes it. */
public final class WorkerDirectorySearchesAccess {
    private WorkerDirectorySearchesAccess() {
    }

    public static byte[] encode(List<PeppolDirectorySearchResult> results) throws IOException {
        return WorkerDirectorySearches.encodeResults(results);
    }
}

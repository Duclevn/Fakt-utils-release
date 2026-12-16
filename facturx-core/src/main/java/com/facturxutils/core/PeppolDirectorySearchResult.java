package com.facturxutils.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One page of Peppol Directory results in one environment. The Directory holds a
 * copy of what participants published; see {@link PeppolDirectoryMatch}.
 *
 * @param totalCount how many participants match in all, as the Directory counts them
 *     (it serves at most {@link PeppolDirectoryQuery#MAX_RESULTS} of them)
 * @param firstIndex zero-based index of the first match on this page
 * @param retryAfterSeconds the wait the Directory asked for on {@link PeppolDirectoryStatus#RATE_LIMITED},
 *     or -1 when it named none
 */
public record PeppolDirectorySearchResult(
    PeppolEnvironment environment,
    PeppolDirectoryStatus status,
    Instant checkedAt,
    int totalCount,
    int firstIndex,
    List<PeppolDirectoryMatch> matches,
    int retryAfterSeconds,
    String message
) {
    public PeppolDirectorySearchResult {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(checkedAt, "checkedAt");
        matches = matches == null ? List.of() : List.copyOf(matches);
        totalCount = Math.max(0, totalCount);
        firstIndex = Math.max(0, firstIndex);
        retryAfterSeconds = Math.max(-1, retryAfterSeconds);
        message = Objects.requireNonNullElse(message, "");
        if (status != PeppolDirectoryStatus.FOUND && !matches.isEmpty()) {
            throw new IllegalArgumentException("Only a found result carries matches.");
        }
        if (matches.size() > PeppolDirectoryQuery.PAGE_SIZE) {
            throw new IllegalArgumentException("A Directory result page holds too many matches.");
        }
    }

    public static PeppolDirectorySearchResult failed(PeppolEnvironment environment, Instant checkedAt,
        String message) {
        return new PeppolDirectorySearchResult(environment, PeppolDirectoryStatus.FAILED, checkedAt, 0, 0,
            List.of(), -1, message);
    }

    public static PeppolDirectorySearchResult rateLimited(PeppolEnvironment environment, Instant checkedAt,
        int retryAfterSeconds) {
        return new PeppolDirectorySearchResult(environment, PeppolDirectoryStatus.RATE_LIMITED, checkedAt, 0, 0,
            List.of(), retryAfterSeconds, "The Peppol Directory asked to wait before the next search.");
    }

    /** How many of the matches the Directory will serve: the total, capped at its maximum. */
    public int servableCount() {
        return Math.min(totalCount, PeppolDirectoryQuery.MAX_RESULTS);
    }

    /** True when another page can be asked for after this one. */
    public boolean hasMore() {
        return status == PeppolDirectoryStatus.FOUND
            && !matches.isEmpty()
            && firstIndex + matches.size() < servableCount()
            && firstIndex / PeppolDirectoryQuery.PAGE_SIZE < PeppolDirectoryQuery.MAX_PAGE_INDEX;
    }
}

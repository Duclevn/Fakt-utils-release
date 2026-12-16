package com.facturxutils.core;

/** Fetches one page of Peppol Directory results; replaceable in tests. */
interface PeppolDirectoryClient {
    Response fetch(PeppolDirectoryQuery query, PeppolEnvironment environment) throws Exception;

    /**
     * What the Directory answered: the HTTP status, the body of a 200 answer (else
     * null) and, for HTTP 429, the Retry-After seconds (else -1).
     */
    record Response(int statusCode, byte[] body, int retryAfterSeconds) {
        public Response {
            body = body == null ? null : body.clone();
        }

        @Override
        public byte[] body() {
            return body == null ? null : body.clone();
        }
    }
}

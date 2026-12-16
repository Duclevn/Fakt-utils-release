package com.facturxutils.core;

public class FacturxException extends RuntimeException {
    public FacturxException(String message) {
        super(message);
    }

    public FacturxException(String message, Throwable cause) {
        super(message, cause);
    }
}


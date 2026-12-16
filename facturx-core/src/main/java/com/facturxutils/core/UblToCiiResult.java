package com.facturxutils.core;

import java.nio.file.Path;

public record UblToCiiResult(
    byte[] xml,
    Path suggestedOutputPath
) {
    public UblToCiiResult {
        xml = xml == null ? new byte[0] : xml.clone();
    }

    @Override
    public byte[] xml() {
        return xml.clone();
    }
}

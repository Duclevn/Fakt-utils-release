package com.facturxutils.core;

import java.nio.file.Path;

public record CiiToUblResult(
    byte[] xml,
    Path suggestedOutputPath
) {
    public CiiToUblResult {
        xml = xml == null ? new byte[0] : xml.clone();
    }

    @Override
    public byte[] xml() {
        return xml.clone();
    }
}

package com.facturxutils.desktop;

import com.facturxutils.core.ValidationReport;
import com.facturxutils.core.XmlSaveValidator;

import java.util.Arrays;
import java.util.Objects;

/**
 * The save pre-validation report, bound to the exact XML bytes it describes.
 *
 * <p>The save dialog validates the edited XML before asking how to proceed. A
 * strict XML save then reuses that report when it is about to write identical
 * bytes, so the invoice is validated once; any other content is validated
 * again by the fallback.
 */
final class PrevalidatedXml implements XmlSaveValidator {
    private final byte[] xml;
    private final ValidationReport report;
    private final XmlSaveValidator fallback;

    PrevalidatedXml(byte[] xml, ValidationReport report, XmlSaveValidator fallback) {
        this.xml = Objects.requireNonNull(xml, "xml").clone();
        this.report = Objects.requireNonNull(report, "report");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
    }

    @Override
    public ValidationReport validate(byte[] candidate, String systemId) {
        return Arrays.equals(xml, candidate) ? report : fallback.validate(candidate, systemId);
    }
}

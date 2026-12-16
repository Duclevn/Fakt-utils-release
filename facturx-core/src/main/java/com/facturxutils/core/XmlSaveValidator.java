package com.facturxutils.core;

/**
 * Validates the XML of a strict save. The save passes a private copy of the
 * exact bytes it will write; an implementation must report on those bytes,
 * for example by running the validation in another process, and must never
 * return a report for different content.
 */
@FunctionalInterface
public interface XmlSaveValidator {
    ValidationReport validate(byte[] xml, String systemId);
}

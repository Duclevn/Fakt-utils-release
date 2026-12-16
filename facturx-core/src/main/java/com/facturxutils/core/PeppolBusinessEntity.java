package com.facturxutils.core;

import java.time.LocalDate;
import java.util.List;

public record PeppolBusinessEntity(
    List<PeppolBusinessName> names,
    String countryCode,
    LocalDate registrationDate
) {
    public PeppolBusinessEntity {
        names = names == null ? List.of() : List.copyOf(names);
        countryCode = countryCode == null ? "" : countryCode.trim();
    }
}

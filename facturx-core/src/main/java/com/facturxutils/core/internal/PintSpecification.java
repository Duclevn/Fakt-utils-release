package com.facturxutils.core.internal;

import org.w3c.dom.Document;

/** The specification (BT-24) of a Peppol PINT invoice, which exists in UBL only and is not based on EN 16931. */
public final class PintSpecification {
    private static final String PINT = "urn:peppol:pint:";
    private static final String UAE_BILLING = PINT + "billing-1@ae-1";
    private static final String UAE_SELF_BILLING = PINT + "selfbilling-1@ae-1";

    private PintSpecification() {
    }

    /** The CustomizationID of a UBL invoice or credit note, without the space around it, or empty. */
    public static String of(Document document) {
        return XmlSupport.text(document, "string(/*/*[local-name()='CustomizationID'])").strip();
    }

    public static boolean isPint(String specification) {
        return specification.startsWith(PINT);
    }

    /** Whether the specification is PINT AE, the format of the United Arab Emirates. */
    public static boolean isUnitedArabEmirates(String specification) {
        return UAE_BILLING.equals(specification) || UAE_SELF_BILLING.equals(specification);
    }

    public static boolean isSelfBilling(String specification) {
        return specification.startsWith(PINT + "selfbilling-");
    }
}

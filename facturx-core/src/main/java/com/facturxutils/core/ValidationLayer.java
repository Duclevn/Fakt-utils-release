package com.facturxutils.core;

public enum ValidationLayer {
    INPUT,
    DDD,
    PHIVE,
    FR_CTC,
    FR_RFE_XSD,
    FR_RFE_PROFILE,
    FR_RFE,
    FR_RFE_EXTENDED,
    FR_RFE_WARNING,
    /** The content rules of e-Rechnung.gv.at, the Austrian public sector's portal, for ebInterface. */
    AT_GOV,
    KALTBLUT,
    MUSTANG,
    XML,
    SAVE;

    public String displayLabel() {
        return switch (this) {
            case FR_CTC -> "France CTC (phive)";
            case FR_RFE_XSD -> "FNFE XSD";
            case FR_RFE_PROFILE -> "FNFE profile";
            case FR_RFE -> "FNFE French reform";
            case FR_RFE_EXTENDED -> "FNFE EXTENDED profile";
            case FR_RFE_WARNING -> "FNFE French reform warning";
            case AT_GOV -> "e-Rechnung.gv.at (Fakt-utils)";
            case KALTBLUT -> "Kaltblut";
            default -> name();
        };
    }
}

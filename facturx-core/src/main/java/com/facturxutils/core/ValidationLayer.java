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
    /** The checks of the Sistema di Interscambio, for FatturaPA. */
    IT_SDI,
    /** The checks of KSeF, for the Polish structured invoice. */
    PL_KSEF,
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
            case IT_SDI -> "SdI (Fakt-utils)";
            case PL_KSEF -> "KSeF (Fakt-utils)";
            case KALTBLUT -> "Kaltblut";
            default -> name();
        };
    }
}

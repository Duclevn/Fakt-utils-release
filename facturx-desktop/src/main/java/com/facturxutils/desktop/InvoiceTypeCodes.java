package com.facturxutils.desktop;

import java.util.Map;

/**
 * The names of the UNCL1001 document type codes an invoice can carry in BT-3: the
 * Peppol BIS Billing 3.0 invoice, credit note and self-billing lists, plus 751
 * (invoice information for accounting purposes, used by Factur-X in France). The
 * table is bundled, so naming a code never needs the network.
 */
final class InvoiceTypeCodes {
    private static final Map<String, String> NAMES = Map.ofEntries(
        // Invoices (UNCL1001-inv)
        Map.entry("71", "Request for payment"),
        Map.entry("80", "Debit note related to goods or services"),
        Map.entry("82", "Metered services invoice"),
        Map.entry("84", "Debit note related to financial adjustments"),
        Map.entry("102", "Tax notification"),
        Map.entry("218", "Final payment request based on completion of work"),
        Map.entry("219", "Payment request for completed units"),
        Map.entry("326", "Partial invoice"),
        Map.entry("331", "Commercial invoice which includes a packing list"),
        Map.entry("380", "Commercial invoice"),
        Map.entry("382", "Commission note"),
        Map.entry("383", "Debit note"),
        Map.entry("384", "Corrected invoice"),
        Map.entry("386", "Prepayment invoice"),
        Map.entry("388", "Tax invoice"),
        Map.entry("389", "Self-billed invoice"),
        Map.entry("393", "Factored invoice"),
        Map.entry("395", "Consignment invoice"),
        Map.entry("553", "Forwarder's invoice discrepancy report"),
        Map.entry("575", "Insurer's invoice"),
        Map.entry("623", "Forwarder's invoice"),
        Map.entry("751", "Invoice information for accounting purposes"),
        Map.entry("780", "Freight invoice"),
        Map.entry("817", "Claim notification"),
        Map.entry("870", "Consular invoice"),
        Map.entry("875", "Partial construction invoice"),
        Map.entry("876", "Partial final construction invoice"),
        Map.entry("877", "Final construction invoice"),
        // Credit notes (UNCL1001-cn)
        Map.entry("81", "Credit note related to goods or services"),
        Map.entry("83", "Credit note related to financial adjustments"),
        Map.entry("381", "Credit note"),
        Map.entry("396", "Factored credit note"),
        Map.entry("532", "Forwarder's credit note"),
        // Self-billing (UNCL1001-sbinv and UNCL1001-sbcn)
        Map.entry("261", "Self billed credit note"),
        Map.entry("527", "Self billed debit note"));

    private InvoiceTypeCodes() {
    }

    /** The registered name of a code, or an empty string for an unknown or missing code. */
    static String name(String code) {
        if (code == null) {
            return "";
        }
        return NAMES.getOrDefault(code.trim(), "");
    }

    /**
     * What the Invoice section shows for BT-3: {@code 380 (Commercial invoice)}. An
     * unknown code shows the number alone; a missing code returns an empty string so
     * the caller can omit the row.
     */
    static String display(String code) {
        String trimmed = code == null ? "" : code.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String name = name(trimmed);
        return name.isEmpty() ? trimmed : trimmed + " (" + name + ")";
    }
}

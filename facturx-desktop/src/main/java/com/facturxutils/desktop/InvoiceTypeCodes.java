package com.facturxutils.desktop;

import java.util.Map;

/**
 * The names of the UNCL1001 document type codes an invoice can carry in BT-3: the
 * Peppol BIS Billing 3.0 invoice, credit note and self-billing lists, plus 751
 * (invoice information for accounting purposes, used by Factur-X in France) and the
 * document types of ebInterface, FatturaPA and KSeF that have a counterpart there.
 * The table is bundled, so naming a code never needs the network.
 */
final class InvoiceTypeCodes {
    private static final Map<String, String> NAMES = Map.ofEntries(
        // Invoices (UNCL1001-inv)
        Map.entry("71", Messages.text("request.for.payment")),
        Map.entry("80", Messages.text("debit.note.related.to.goods.or.services")),
        Map.entry("82", Messages.text("metered.services.invoice")),
        Map.entry("84", Messages.text("debit.note.related.to.financial.adjustments")),
        Map.entry("102", Messages.text("tax.notification")),
        Map.entry("218", Messages.text("final.payment.request.based.on.completion.of")),
        Map.entry("219", Messages.text("payment.request.for.completed.units")),
        Map.entry("326", Messages.text("partial.invoice")),
        Map.entry("331", Messages.text("commercial.invoice.which.includes.a.packing.list")),
        Map.entry("380", Messages.text("commercial.invoice")),
        Map.entry("382", Messages.text("commission.note")),
        Map.entry("383", Messages.text("debit.note")),
        Map.entry("384", Messages.text("corrected.invoice")),
        Map.entry("386", Messages.text("prepayment.invoice")),
        Map.entry("388", Messages.text("tax.invoice")),
        Map.entry("389", Messages.text("self.billed.invoice")),
        Map.entry("393", Messages.text("factored.invoice")),
        Map.entry("395", Messages.text("consignment.invoice")),
        Map.entry("553", Messages.text("forwarder.s.invoice.discrepancy.report")),
        Map.entry("575", Messages.text("insurer.s.invoice")),
        Map.entry("623", Messages.text("forwarder.s.invoice")),
        Map.entry("751", Messages.text("invoice.information.for.accounting.purposes")),
        Map.entry("780", Messages.text("freight.invoice")),
        Map.entry("817", Messages.text("claim.notification")),
        Map.entry("870", Messages.text("consular.invoice")),
        Map.entry("875", Messages.text("partial.construction.invoice")),
        Map.entry("876", Messages.text("partial.final.construction.invoice")),
        Map.entry("877", Messages.text("final.construction.invoice")),
        // Credit notes (UNCL1001-cn)
        Map.entry("81", Messages.text("credit.note.related.to.goods.or.services")),
        Map.entry("83", Messages.text("credit.note.related.to.financial.adjustments")),
        Map.entry("381", Messages.text("credit.note")),
        Map.entry("396", Messages.text("factored.credit.note")),
        Map.entry("532", Messages.text("forwarder.s.credit.note")),
        // Self-billing (UNCL1001-sbinv and UNCL1001-sbcn)
        Map.entry("261", Messages.text("self.billed.credit.note")),
        Map.entry("527", Messages.text("self.billed.debit.note")),
        // The words of ebInterface that do not explain themselves
        Map.entry("CreditMemo", Messages.text("credit.note")),
        Map.entry("InvoiceForAdvancePayment", Messages.text("prepayment.invoice")),
        Map.entry("InvoiceForPartialDelivery", Messages.text("partial.invoice")),
        // FatturaPA
        Map.entry("TD01", Messages.text("invoice")),
        Map.entry("TD02", Messages.text("prepayment.invoice")),
        Map.entry("TD04", Messages.text("credit.note")),
        Map.entry("TD05", Messages.text("debit.note")),
        // KSeF
        Map.entry("VAT", Messages.text("invoice")),
        Map.entry("KOR", Messages.text("corrected.invoice")),
        Map.entry("ZAL", Messages.text("prepayment.invoice")));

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

package com.facturxutils.core;

public record InvoiceSummary(
    String invoiceId,
    String typeCode,
    String issueDate,
    String sellerName,
    String buyerName,
    String currency,
    int lineCount,
    String taxTotal,
    String grandTotal,
    String duePayable,
    String guidelineId,
    String syntaxId,
    String profileName,
    String vesId
) {
    public static InvoiceSummary empty() {
        return new InvoiceSummary("", "", "", "", "", "", 0, "", "", "", "", "", "", "");
    }
}

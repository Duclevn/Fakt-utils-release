package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class InvoiceTypeCodesTest {
    @Test
    void namesTheCommonCodes() {
        assertEquals("380 (Commercial invoice)", InvoiceTypeCodes.display("380"));
        assertEquals("381 (Credit note)", InvoiceTypeCodes.display("381"));
        assertEquals("751 (Invoice information for accounting purposes)", InvoiceTypeCodes.display("751"));
        assertEquals("389 (Self-billed invoice)", InvoiceTypeCodes.display("389"));
        assertEquals("261 (Self billed credit note)", InvoiceTypeCodes.display("261"));
    }

    @Test
    void coversEveryCodeOfTheBillingLists() {
        for (String code : new String[] {
            "71", "80", "82", "84", "102", "218", "219", "326", "331", "380", "382", "383", "384", "386", "388",
            "389", "393", "395", "553", "575", "623", "780", "817", "870", "875", "876", "877",
            "81", "83", "381", "396", "532", "527", "261", "751"}) {
            assertEquals(false, InvoiceTypeCodes.name(code).isEmpty(), code);
        }
    }

    @Test
    void showsAnUnknownCodeAloneAndOmitsAMissingOne() {
        assertEquals("999", InvoiceTypeCodes.display("999"));
        assertEquals("", InvoiceTypeCodes.display(""));
        assertEquals("", InvoiceTypeCodes.display(null));
        assertEquals(InvoiceTypeCodes.display("380"), InvoiceTypeCodes.display(" 380 "));
    }
}

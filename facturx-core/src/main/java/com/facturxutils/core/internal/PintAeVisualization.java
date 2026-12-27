package com.facturxutils.core.internal;

import com.helger.phlox.api.i18n.DefaultPhloxLabelResolver;
import com.helger.phlox.api.i18n.IPhloxLabelResolver;
import com.helger.phlox.api.model.PhloxAdditionalTerm;
import com.helger.phlox.api.model.PhloxInvoice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.w3c.dom.Document;

/**
 * What Visualize from XML shows of an invoice of the United Arab Emirates (Peppol PINT AE) beside the EN 16931
 * terms: the transaction types (BTAE-02), the kind of each party's legal registration (BTAE-15, BTAE-16) and the
 * names of a UAE tax invoice and tax credit note.
 * Code lists: https://docs.peppol.eu/poac/ae/pint-ae/bis/
 */
final class PintAeVisualization {
    private static final String TRANSACTION_TYPE = "BTAE-02";
    private static final String REGISTRATION_TYPE = "BTAE-15";
    private static final Map<String, String> TERM_NAMES = Map.of(
        TRANSACTION_TYPE, "Transaction type",
        REGISTRATION_TYPE, "Legal ID type");

    /** The transaction type of each position in BTAE-02. */
    private static final List<String> TRANSACTION_TYPES = List.of("Free trade zone", "Deemed supply",
        "Profit margin scheme", "Summary invoice", "Continuous supply", "Disclosed agent billing", "E-commerce",
        "Exports");
    private static final Map<String, String> REGISTRATION_TYPES = Map.of(
        "TL", "Commercial/Trade license",
        "EID", "Emirates ID",
        "PAS", "Passport",
        "CD", "Cabinet decision");

    static final IPhloxLabelResolver LABELS = new IPhloxLabelResolver() {
        @Override
        public String getLabel(String key, Locale locale) {
            String name = TERM_NAMES.get(key);
            return name == null ? DefaultPhloxLabelResolver.INSTANCE.getLabel(key, locale) : name;
        }

        @Override
        public String getCodeLabel(String list, String code, Locale locale) {
            if ("doctype".equals(list)) {
                if ("380".equals(code)) {
                    return "Tax invoice";
                }
                if ("381".equals(code)) {
                    return "Tax credit note";
                }
            }
            return DefaultPhloxLabelResolver.INSTANCE.getCodeLabel(list, code, locale);
        }
    };

    private PintAeVisualization() {
    }

    static void addTerms(Document document, PhloxInvoice invoice) {
        String types = transactionTypes(text(document, "/*/*[local-name()='ProfileExecutionID']"));
        if (!types.isEmpty()) {
            invoice.additionalTerms().add(new PhloxAdditionalTerm(TRANSACTION_TYPE, types));
        }
        if (invoice.getSeller() != null) {
            addRegistrationType(document, "AccountingSupplierParty", invoice.getSeller().additionalTerms());
        }
        if (invoice.getBuyer() != null) {
            addRegistrationType(document, "AccountingCustomerParty", invoice.getBuyer().additionalTerms());
        }
    }

    /** The names of the positions set to 1; empty when none is, and the value itself when it is not such a code. */
    static String transactionTypes(String code) {
        if (!code.matches("[01]{8}")) {
            return code;
        }
        List<String> names = new ArrayList<>();
        for (int position = 0; position < code.length(); position++) {
            if (code.charAt(position) == '1') {
                names.add(TRANSACTION_TYPES.get(position));
            }
        }
        return String.join(", ", names);
    }

    /** The kind of registration with its authority (or, for a passport, the issuing country). */
    private static void addRegistrationType(Document document, String party, List<PhloxAdditionalTerm> terms) {
        String company = "/*/*[local-name()='" + party + "']/*[local-name()='Party']"
            + "/*[local-name()='PartyLegalEntity']/*[local-name()='CompanyID']";
        String type = text(document, company + "/@schemeAgencyID");
        if (type.isEmpty()) {
            return;
        }
        String authority = text(document, company + "/@schemeAgencyName");
        String name = REGISTRATION_TYPES.getOrDefault(type, type);
        terms.add(new PhloxAdditionalTerm(REGISTRATION_TYPE, authority.isEmpty() ? name : name + " · " + authority));
    }

    private static String text(Document document, String path) {
        return XmlSupport.text(document, "string(" + path + ")").strip();
    }
}

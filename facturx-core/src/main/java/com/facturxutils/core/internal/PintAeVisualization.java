package com.facturxutils.core.internal;

import com.helger.phlox.api.model.PhloxAdditionalTerm;
import com.helger.phlox.api.model.PhloxInvoice;
import java.util.ArrayList;
import java.util.List;
import org.w3c.dom.Document;

/**
 * What Visualize from XML shows of an invoice of the United Arab Emirates (Peppol PINT AE) beside the EN 16931
 * terms: the transaction types (BTAE-02), the kind of each party's legal registration (BTAE-15, BTAE-16) and the
 * names of a UAE tax invoice and tax credit note. The names are the ae... entries of the visualization labels.
 * Code lists: https://docs.peppol.eu/poac/ae/pint-ae/bis/
 */
final class PintAeVisualization {
    private static final String TRANSACTION_TYPE = "BTAE-02";
    private static final String REGISTRATION_TYPE = "BTAE-15";

    private PintAeVisualization() {
    }

    static void addTerms(Document document, PhloxInvoice invoice, VisualizationLabels labels) {
        String types = transactionTypes(text(document, "/*/*[local-name()='ProfileExecutionID']"), labels);
        if (!types.isEmpty()) {
            invoice.additionalTerms().add(new PhloxAdditionalTerm(TRANSACTION_TYPE, types));
        }
        if (invoice.getSeller() != null) {
            addRegistrationType(document, "AccountingSupplierParty", invoice.getSeller().additionalTerms(), labels);
        }
        if (invoice.getBuyer() != null) {
            addRegistrationType(document, "AccountingCustomerParty", invoice.getBuyer().additionalTerms(), labels);
        }
    }

    /** The names of the positions set to 1; empty when none is, and the value itself when it is not such a code. */
    static String transactionTypes(String code, VisualizationLabels labels) {
        if (!code.matches("[01]{8}")) {
            return code;
        }
        List<String> names = new ArrayList<>();
        for (int position = 0; position < code.length(); position++) {
            if (code.charAt(position) == '1') {
                names.add(labels.text("ae.transaction." + position, ""));
            }
        }
        return String.join(", ", names);
    }

    /** The kind of registration with its authority (or, for a passport, the issuing country). */
    private static void addRegistrationType(Document document, String party, List<PhloxAdditionalTerm> terms,
                                            VisualizationLabels labels) {
        String company = "/*/*[local-name()='" + party + "']/*[local-name()='Party']"
            + "/*[local-name()='PartyLegalEntity']/*[local-name()='CompanyID']";
        String type = text(document, company + "/@schemeAgencyID");
        if (type.isEmpty()) {
            return;
        }
        String authority = text(document, company + "/@schemeAgencyName");
        String name = labels.text("ae.registration." + type, type);
        terms.add(new PhloxAdditionalTerm(REGISTRATION_TYPE, authority.isEmpty() ? name : name + " · " + authority));
    }

    private static String text(Document document, String path) {
        return XmlSupport.text(document, "string(" + path + ")").strip();
    }
}

package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The core explains a Peppol lookup and its own validation notices in English sentences, which this says in the UI
 * language. A text is one or more of the sentences below, in order; anything else, such as the message of a
 * validator's rule, is shown as it is.
 */
final class CoreSentences {
    private static final Pattern ARGUMENT = Pattern.compile("\\{\\d}");

    private record Sentence(String key, Pattern english) {
    }

    private static final List<Sentence> SENTENCES = List.of(
        sentence("compatibility.lookup.in.progress", "Participant lookup in progress."),
        sentence("compatibility.unavailable", "Invoice document type or SMP lookup result is unavailable."),
        sentence("compatibility.not.published", "The SMP does not publish the invoice document type."),
        sentence("compatibility.inconclusive", "The SMP document-type result is inconclusive because one or more lookups failed."),
        sentence("compatibility.business.process", "The invoice's business process (BT-23) {0} is not a Peppol transport process."),
        sentence("compatibility.no.definition", "The matched document type has no bundled eDEC definition; allowed processes cannot be inferred."),
        sentence("compatibility.deprecated", "The matched document type is deprecated but remains usable for existing documents."),
        sentence("compatibility.wildcard", "The SMP registration is a Peppol Wildcard Scheme entry."),
        sentence("compatibility.removed", "The matched Peppol document type is removed from the current eDEC code list; it cannot establish current compatibility."),
        sentence("compatibility.abstract", "The matched Peppol document type is abstract and cannot be used as a concrete invoice type."),
        sentence("compatibility.registration.removed", "The matched SMP document-type registration is removed from the current eDEC code list; it cannot establish current compatibility."),
        sentence("compatibility.cannot.verify", "The concrete document type definition is unavailable, so the supplied process cannot be verified."),
        sentence("compatibility.not.allowed", "The supplied process is not an allowed process for the matched document type; choose one of the allowed processes. Active allowed AS4 v2 processes: {0}."),
        sentence("compatibility.metadata.unavailable", "The document type is published, but SMP process/endpoint metadata is unavailable."),
        sentence("compatibility.unresolved", "The transport process is unresolved; select an allowed process."),
        sentence("compatibility.no.allowed.set", "No authoritative allowed process set is available from the bundled eDEC definition."),
        sentence("compatibility.active.processes", "Active allowed AS4 v2 processes: {0}."),
        sentence("compatibility.no.endpoint.for.process", "The document type is published, but no endpoint advertises the requested allowed process."),
        sentence("compatibility.no.active.endpoint", "The document type and process are published, but no active advertised Peppol AS4 v2 endpoint metadata is available."),
        sentence("compatibility.supported", "The document type and requested process have active advertised Peppol AS4 v2 endpoint metadata."),
        sentence("lookup.result.not.registered", "Participant is not registered in this environment."),
        sentence("lookup.result.active", "Participant publishes an active Peppol Billing endpoint."),
        sentence("lookup.result.unverified", "Registered, but some Billing metadata could not be verified."),
        sentence("lookup.result.no.endpoint", "Registered, with no active Peppol Billing endpoint published."),
        sentence("rules.not.run.business", "The business rules were not run because the XML does not match the schema. Correct the XSD errors and validate again."),
        sentence("rules.not.run.ctc", "The France CTC rules were not run because the XML does not match the schema. Correct the XSD errors and validate again."),
        sentence("notice.no.rule.set", "No phive rule set is registered for VESID {0}."),
        sentence("notice.no.base.rule.set", "No layer-1 phive rule set is registered for VESID {0}."),
        sentence("notice.no.base.vesid", "No layer-1 compliance VESID could be determined for this XML profile."),
        sentence("notice.no.vesid", "DDD could not determine a VESID for this XML payload."),
        sentence("notice.no.ctc", "Helger phive France CTC validation is not available for this XML profile."),
        sentence("notice.no.version", "Version {0} of rule set {1} is not registered. Registered versions, newest first: {2}."),
        sentence("notice.pdf.not.validated", "Could not validate PDF with Kaltblut: {0}"),
        sentence("notice.xml.not.validated", "Could not validate embedded XML: {0}"),
        sentence("notice.at.version", "{0} is not supported. e-Rechnung.gv.at accepts the versions {1}."),
        sentence("notice.at.scope", "Checked: the {0} schema and the content rules of e-Rechnung.gv.at. The amounts were not recalculated."),
        sentence("notice.at.document.type", "The document type {0} is not accepted. Use Invoice, InvoiceForAdvancePayment, InvoiceForPartialDelivery, FinalSettlement or CreditMemo."),
        sentence("notice.at.supplier", "The supplier number (InvoiceRecipientsBillerID) is missing."),
        sentence("notice.at.email", "An email address of the biller is missing."),
        sentence("notice.at.delivery", "The delivery date or service period is missing."),
        sentence("notice.at.delivery.text", "The delivery description is longer than 500 characters."),
        sentence("notice.at.order", "The order reference (OrderReference/OrderID) is missing."),
        sentence("notice.at.order.position", "A 10-digit federal order number needs the number of the order position in every line (InvoiceRecipientsOrderReference/OrderPositionNumber)."),
        sentence("notice.at.one.order", "The line names another order than the invoice. An invoice may refer to one order only."),
        sentence("notice.at.lines", "The invoice has more than 999 lines."),
        sentence("notice.at.base.quantity", "Neither the quantity nor the unit price divided by BaseQuantity has at most 4 decimals."),
        sentence("notice.at.discount", "A cash discount must be above 0 % and below 100 %."),
        sentence("notice.at.discounts", "The invoice has more than 2 cash discounts."),
        sentence("notice.at.payment", "The payment method is missing."),
        sentence("notice.at.no.payment", "NoPayment is for credit notes and invoices with nothing to pay."),
        sentence("notice.at.payment.method", "PaymentCard and OtherPayment are not accepted. Use UniversalBankTransaction or SEPADirectDebit."),
        sentence("notice.at.account", "A bank transfer needs exactly one BeneficiaryAccount."),
        sentence("notice.at.iban", "The IBAN of the account is missing."),
        sentence("notice.at.direct.debit", "The SEPA direct debit lacks {0}."));

    private CoreSentences() {
    }

    private static Sentence sentence(String key, String english) {
        StringBuilder regex = new StringBuilder();
        Matcher argument = ARGUMENT.matcher(english);
        int at = 0;
        while (argument.find()) {
            regex.append(Pattern.quote(english.substring(at, argument.start())));
            at = argument.end();
            // The value holds no sentence end of its own: process identifiers have dots but no dot and space.
            regex.append(at == english.length() ? "(.+)" : "(.+?)");
        }
        String rest = english.substring(at);
        regex.append(Pattern.quote(rest)).append(at > 0 && rest.equals(".") ? "(?= |$)" : "");
        return new Sentence(key, Pattern.compile(regex.toString(), Pattern.DOTALL));
    }

    static String text(String reason) {
        if (reason == null || Messages.LANGUAGE.equals("en")) {
            return reason;
        }
        List<String> said = new ArrayList<>();
        int at = 0;
        while (at < reason.length()) {
            int start = at;
            for (Sentence sentence : SENTENCES) {
                Matcher matcher = sentence.english().matcher(reason).region(start, reason.length());
                if (matcher.lookingAt()) {
                    Object[] values = new Object[matcher.groupCount()];
                    for (int index = 0; index < values.length; index++) {
                        values[index] = matcher.group(index + 1);
                    }
                    said.add(Messages.text(sentence.key(), values));
                    at = matcher.end();
                    break;
                }
            }
            if (at == start) {
                return reason;
            }
            while (at < reason.length() && reason.charAt(at) == ' ') {
                at++;
            }
        }
        return String.join(" ", said);
    }
}

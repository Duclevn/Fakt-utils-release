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
        sentence("notice.at.direct.debit", "The SEPA direct debit lacks {0}."),
        sentence("notice.it.version", "{0} is not supported. Fakt-utils checks the ordinary FatturaPA invoice, format 1.2."),
        sentence("notice.it.scope", "Checked: the {0} schema and the checks of the Sistema di Interscambio (SdI) that need no register. Tax numbers, recipient codes and duplicates were not looked up."),
        sentence("notice.it.lot", "The file holds {0} invoices. The Overview shows the first one."),
        sentence("notice.it.format", "FormatoTrasmissione and the attribute versione differ."),
        sentence("notice.it.recipient", "CodiceDestinatario has 6 characters in an invoice to a public body (FPA12) and 7 in any other invoice (FPR12)."),
        sentence("notice.it.recipient.abroad", "The recipient code XXXXXXX is for buyers outside Italy."),
        sentence("notice.it.mailbox", "PECDestinatario is a mailbox of the SdI, not of the buyer."),
        sentence("notice.it.vat.number", "The Italian VAT number has a wrong length or check digit. The SdI refuses numbers that are not registered."),
        sentence("notice.it.date", "The invoice date is in the future. The SdI refuses the file until that day."),
        sentence("notice.it.number", "The invoice number has no digit."),
        sentence("notice.it.credit.note", "The credit note is older than the invoice it refers to."),
        sentence("notice.it.fund.withholding", "The welfare fund contribution is subject to withholding tax, but DatiRitenuta is missing."),
        sentence("notice.it.line.withholding", "A line is subject to withholding tax, but DatiRitenuta is missing."),
        sentence("notice.it.buyer", "The buyer needs a VAT number (IdFiscaleIVA) or a tax code (CodiceFiscale)."),
        sentence("notice.it.buyer.vat", "The document type {0} needs the VAT number of the buyer (IdFiscaleIVA)."),
        sentence("notice.it.parties.differ", "With the document type {0} the seller and the buyer must differ."),
        sentence("notice.it.parties.same", "With the document type TD21 the seller and the buyer must be the same."),
        sentence("notice.it.seller.abroad", "The document type {0} needs a seller outside Italy."),
        sentence("notice.it.seller.italian", "The document type TD29 needs an Italian seller."),
        sentence("notice.it.one.italian", "The seller or the buyer must be Italian."),
        sentence("notice.it.no.zero.rate", "The document type TD21 allows no line with a VAT rate of zero."),
        sentence("notice.it.line.total", "PrezzoTotale should be {0} (unit price with its discounts and surcharges, times quantity)."),
        sentence("notice.it.split.payment", "Split payment (EsigibilitaIVA S) cannot be combined with reverse charge (Natura N6)."),
        sentence("notice.it.tax", "Imposta should be {0} (VAT rate times ImponibileImporto)."),
        sentence("notice.it.missing.rate", "No DatiRiepilogo has the VAT rate {0}."),
        sentence("notice.it.missing.nature", "No DatiRiepilogo has the Natura {0}."),
        sentence("notice.it.taxable", "ImponibileImporto at the VAT rate {0} differs by {1} from the lines."),
        sentence("notice.it.rate", "The VAT rate is not a percentage. Write 22.00, not 0.22."),
        sentence("notice.it.nature", "A VAT rate of zero needs Natura, the reason."),
        sentence("notice.it.nature.unexpected", "Natura is only for a VAT rate of zero."),
        sentence("notice.it.nature.retired", "Natura {0} is no longer accepted. Use a detailed code, such as {1}."),
        sentence("notice.it.adjustment", "The discount or surcharge has neither Percentuale nor Importo."),
        sentence("notice.it.duplicate", "Two invoices of the file have the same number."),
        sentence("notice.pl.version", "{0} is not supported. Fakt-utils checks the structures FA(3) and FA(2)."),
        sentence("notice.pl.scope", "Checked: the {0} schema and what KSeF checks in the file itself. The amounts were not recalculated."),
        sentence("notice.pl.encoding", "KSeF takes UTF-8 without a byte order mark only."),
        sentence("notice.pl.size", "The file is larger than KSeF usually takes: 1 MB, or 3 MB with an attachment."),
        sentence("notice.pl.old.structure", "KSeF takes new invoices in the structure FA(3) only, since 2026-02-01."),
        sentence("notice.pl.instruction", "KSeF takes no XML processing instructions."),
        sentence("notice.pl.character", "The text holds a control character that KSeF does not take."),
        sentence("notice.pl.date", "The invoice date is in the future. KSeF refuses the file until that day."),
        sentence("notice.pl.nip", "The NIP has a wrong check digit."),
        sentence("notice.pl.nip.unit", "The NIP in the internal identifier has a wrong check digit."));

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

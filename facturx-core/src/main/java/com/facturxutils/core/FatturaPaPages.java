package com.facturxutils.core;

import com.helger.phlox.api.model.PhloxBuyer;
import com.helger.phlox.api.model.PhloxContact;
import com.helger.phlox.api.model.PhloxCreditTransfer;
import com.helger.phlox.api.model.PhloxDocumentAllowance;
import com.helger.phlox.api.model.PhloxDocumentCharge;
import com.helger.phlox.api.model.PhloxDocumentTotals;
import com.helger.phlox.api.model.PhloxIdentifier;
import com.helger.phlox.api.model.PhloxInvoice;
import com.helger.phlox.api.model.PhloxInvoiceLine;
import com.helger.phlox.api.model.PhloxInvoicingPeriod;
import com.helger.phlox.api.model.PhloxItem;
import com.helger.phlox.api.model.PhloxLineVat;
import com.helger.phlox.api.model.PhloxPaymentInstructions;
import com.helger.phlox.api.model.PhloxPaymentTerms;
import com.helger.phlox.api.model.PhloxPostalAddress;
import com.helger.phlox.api.model.PhloxPriceDetails;
import com.helger.phlox.api.model.PhloxProcessControl;
import com.helger.phlox.api.model.PhloxSeller;
import com.helger.phlox.api.model.PhloxSellerTaxRepresentative;
import com.helger.phlox.api.model.PhloxSupportingDocument;
import com.helger.phlox.api.model.PhloxVatBreakdown;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.w3c.dom.Element;

/** The pages of a FatturaPA file, one document for each invoice in it. Each has a reader of its own. */
final class FatturaPaPages extends NationalPageReader {
    /** What a document can refer to, in the order of the schema. */
    private static final List<String> REFERENCES = List.of("DatiOrdineAcquisto", "DatiContratto", "DatiConvenzione",
        "DatiRicezione", "DatiFattureCollegate", "DatiSAL", "DatiDDT", "FatturaPrincipale");

    private final Element root;
    private final Element body;
    private final PhloxInvoice invoice = new PhloxInvoice();
    private final Map<String, String> labels = new HashMap<>();

    private FatturaPaPages(Element root, Element body, NationalPageTexts texts) {
        super(texts);
        this.root = root;
        this.body = body;
    }

    static List<NationalPage> read(Element root, NationalPageTexts texts, String profileName) {
        List<Element> bodies = children(root, "FatturaElettronicaBody");
        if (bodies.isEmpty()) {
            return List.of(new FatturaPaPages(root, null, texts).read(profileName));
        }
        return bodies.stream().map(body -> new FatturaPaPages(root, body, texts).read(profileName)).toList();
    }

    @Override
    Set<String> flags() {
        return Set.of("Ritenuta", "BolloVirtuale", "Art73");
    }

    @Override
    Set<String> groups() {
        return Set.of("FatturaElettronicaHeader", "DatiGenerali", "DatiGeneraliDocumento", "DatiBeniServizi");
    }

    private NationalPage read(String profileName) {
        Element header = child(root, "FatturaElettronicaHeader");
        Element general = child(body, "DatiGenerali", "DatiGeneraliDocumento");
        invoice.setNumber(text(general, "Numero"))
            .setIssueDate(date(general, "Data"))
            .setTypeCode(texts.value("TipoDocumento", text(general, "TipoDocumento")))
            .setCurrency(text(general, "Divisa"))
            .setProcessControl(new PhloxProcessControl()
                .setSpecificationIdentifier(joined(" ", profileName, attribute(root, "versione"))));
        seller(child(header, "CedentePrestatore"));
        representative(child(header, "RappresentanteFiscale"));
        buyer(child(header, "CessionarioCommittente"), text(header, "DatiTrasmissione", "CodiceDestinatario"));
        references(child(body, "DatiGenerali"));
        for (Element line : children(child(body, "DatiBeniServizi"), "DettaglioLinee")) {
            invoice.lines().add(line(line));
        }
        adjustments(general);
        for (Element recap : children(child(body, "DatiBeniServizi"), "DatiRiepilogo")) {
            invoice.vatBreakdowns().add(breakdown(recap));
        }
        BigDecimal due = payment();
        totals(general, due);
        for (Element reason : children(general, "Causale")) {
            note(invoice, "", own(reason));
        }
        attachments();
        notes(invoice, body);
        notes(invoice, header);
        note(invoice, texts.field("FatturaElettronica"), joined(rootAttributes()));
        return new NationalPage(invoice, labels);
    }

    private List<Entry> rootAttributes() {
        String system = attribute(root, "SistemaEmittente");
        return system.isEmpty() ? List.of() : List.of(new Entry(texts.field("SistemaEmittente"), system));
    }

    // ---- Parties ----

    private void seller(Element party) {
        PhloxSeller seller = new PhloxSeller().setName(name(child(party, "DatiAnagrafici", "Anagrafica")))
            .setVatIdentifier(orNull(vatNumber(child(party, "DatiAnagrafici", "IdFiscaleIVA"))))
            .setPostalAddress(address(child(party, "Sede")))
            .setContact(contact(child(party, "Contatti")));
        Element register = child(party, "IscrizioneREA");
        if (register != null) {
            seller.setLegalRegistration(new PhloxIdentifier(
                "REA " + text(register, "Ufficio") + "-" + text(register, "NumeroREA"), null));
        }
        terms(seller.additionalTerms(), partyRest(party));
        invoice.setSeller(seller);
    }

    private void buyer(Element party, String recipientCode) {
        PhloxBuyer buyer = new PhloxBuyer().setName(name(child(party, "DatiAnagrafici", "Anagrafica")))
            .setVatIdentifier(orNull(vatNumber(child(party, "DatiAnagrafici", "IdFiscaleIVA"))))
            .setPostalAddress(address(child(party, "Sede")));
        term(buyer.additionalTerms(), texts.field("CodiceDestinatario"), recipientCode);
        term(buyer.additionalTerms(), texts.field("PECDestinatario"),
            text(root, "FatturaElettronicaHeader", "DatiTrasmissione", "PECDestinatario"));
        terms(buyer.additionalTerms(), partyRest(party));
        invoice.setBuyer(buyer);
    }

    /** The fields of the personal data one by one, then what else the party has. */
    private List<Entry> partyRest(Element party) {
        List<Entry> entries = new ArrayList<>(rest(child(party, "DatiAnagrafici", "Anagrafica")));
        entries.addAll(rest(child(party, "DatiAnagrafici")));
        entries.addAll(rest(child(party, "IscrizioneREA")));
        entries.addAll(rest(child(party, "Contatti")));
        entries.addAll(rest(party));
        return entries;
    }

    private void representative(Element party) {
        if (party != null) {
            invoice.setSellerTaxRepresentative(new PhloxSellerTaxRepresentative()
                .setName(name(child(party, "DatiAnagrafici", "Anagrafica")))
                .setVatIdentifier(vatNumber(child(party, "DatiAnagrafici", "IdFiscaleIVA"))));
        }
    }

    private String name(Element person) {
        return joined(" ", text(person, "Denominazione"), text(person, "Nome"), text(person, "Cognome"));
    }

    private String vatNumber(Element number) {
        return text(number, "IdPaese") + text(number, "IdCodice");
    }

    private PhloxPostalAddress address(Element address) {
        return address == null ? null : new PhloxPostalAddress()
            .setLine1(joined(" ", text(address, "Indirizzo"), text(address, "NumeroCivico")))
            .setPostCode(text(address, "CAP"))
            .setCity(joined(" ", text(address, "Comune"), inBrackets(text(address, "Provincia"))))
            .setCountryCode(text(address, "Nazione"));
    }

    private static String inBrackets(String text) {
        return text.isEmpty() ? "" : "(" + text + ")";
    }

    private PhloxContact contact(Element contact) {
        PhloxContact result = new PhloxContact()
            .setTelephone(orNull(text(contact, "Telefono"))).setEmail(orNull(text(contact, "Email")));
        return result.isEmpty() ? null : result;
    }

    // ---- References ----

    private void references(Element general) {
        for (String name : REFERENCES) {
            for (Element reference : children(general, name)) {
                String number = joined(" ", text(reference, "IdDocumento"), text(reference, "NumeroDDT"),
                    text(reference, "RiferimentoFase"), text(reference, "NumeroFatturaPrincipale"));
                String day = joined(" ", texts.date(date(reference, "Data")), texts.date(date(reference, "DataDDT")),
                    texts.date(date(reference, "DataFatturaPrincipale")));
                String lines = String.join(", ", children(reference, "RiferimentoNumeroLinea").stream().map(this::own).toList());
                term(invoice.additionalTerms(), texts.field(name), dotted(number, day,
                    lines.isEmpty() ? "" : texts.field("RiferimentoNumeroLinea") + " " + lines, joined(rest(reference))));
            }
        }
    }

    // ---- Lines ----

    private PhloxInvoiceLine line(Element element) {
        PhloxInvoiceLine line = new PhloxInvoiceLine().setID(text(element, "NumeroLinea"))
            .setItem(new PhloxItem().setName(text(element, "Descrizione")))
            .setQuantity(number(element, "Quantita")).setQuantityUnit(orNull(text(element, "UnitaMisura")))
            .setPrice(new PhloxPriceDetails().setNetPrice(number(element, "PrezzoUnitario")))
            .setNetAmount(number(element, "PrezzoTotale"))
            .setLineVat(new PhloxLineVat().setRate(number(element, "AliquotaIVA"))
                .setCategoryCode(orNull(text(element, "Natura"))));
        if (has(element, "DataInizioPeriodo") || has(element, "DataFinePeriodo")) {
            line.setPeriod(new PhloxInvoicingPeriod()
                .setStartDate(date(element, "DataInizioPeriodo")).setEndDate(date(element, "DataFinePeriodo")));
        }
        List<Entry> details = new ArrayList<>();
        for (Element code : children(element, "CodiceArticolo")) {
            details.add(new Entry(text(code, "CodiceTipo"), text(code, "CodiceValore")));
        }
        // The change applies to the unit price, by a rate or an amount, so it is shown as it is stated.
        for (Element change : children(element, "ScontoMaggiorazione")) {
            details.add(new Entry(changeName(change), change(change)));
        }
        for (Element other : children(element, "AltriDatiGestionali")) {
            details.add(new Entry(text(other, "TipoDato"), dotted(text(other, "RiferimentoTesto"),
                texts.number(number(other, "RiferimentoNumero")), texts.date(date(other, "RiferimentoData")), joined(rest(other)))));
        }
        details.addAll(rest(element));
        attributes(line, details);
        return line;
    }

    private String changeName(Element change) {
        String kind = text(change, "Tipo");
        return texts.common("MG".equals(kind) ? "surcharge" : "discount");
    }

    private String change(Element change) {
        BigDecimal percent = number(change, "Percentuale");
        return dotted(percent == null ? "" : texts.number(percent) + " %",
            texts.number(number(change, "Importo")), joined(rest(change)));
    }

    // ---- Allowances, charges, taxes and totals ----

    private void adjustments(Element general) {
        for (Element change : children(general, "ScontoMaggiorazione")) {
            BigDecimal percent = number(change, "Percentuale");
            BigDecimal amount = number(change, "Importo");
            if ("MG".equals(text(change, "Tipo"))) {
                invoice.documentCharges().add(new PhloxDocumentCharge().setPercentage(percent).setAmount(amount));
            } else {
                invoice.documentAllowances().add(new PhloxDocumentAllowance().setPercentage(percent).setAmount(amount));
            }
        }
        // The contribution to a professional's pension fund is part of the taxable amount, as a charge is.
        for (Element fund : children(general, "DatiCassaPrevidenziale")) {
            invoice.documentCharges().add(new PhloxDocumentCharge()
                .setReasonCode(text(fund, "TipoCassa")).setPercentage(number(fund, "AlCassa"))
                .setAmount(number(fund, "ImportoContributoCassa")).setBaseAmount(number(fund, "ImponibileCassa"))
                .setVatRate(number(fund, "AliquotaIVA")).setVatCategoryCode(orNull(text(fund, "Natura")))
                .setReason(joined("; ", texts.field("DatiCassaPrevidenziale"), joined(rest(fund)))));
        }
    }

    private PhloxVatBreakdown breakdown(Element recap) {
        String nature = text(recap, "Natura");
        String due = text(recap, "EsigibilitaIVA");
        return new PhloxVatBreakdown().setRate(number(recap, "AliquotaIVA"))
            .setCategoryCode(nature.isEmpty() ? texts.common("vat") : texts.value("Natura", nature))
            .setTaxableAmount(number(recap, "ImponibileImporto")).setTaxAmount(number(recap, "Imposta"))
            .setExemptionReason(orNull(dotted(text(recap, "RiferimentoNormativo"),
                due.isEmpty() ? "" : texts.value("EsigibilitaIVA", due), joined(rest(recap)))));
    }

    private void totals(Element general, BigDecimal stated) {
        BigDecimal taxable = sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxableAmount));
        BigDecimal tax = sum(invoice.vatBreakdowns().stream().map(PhloxVatBreakdown::getTaxAmount));
        BigDecimal total = number(general, "ImportoTotaleDocumento");
        if (total == null && taxable != null) {
            total = taxable.add(zeroIfNull(tax));
        }
        BigDecimal withheld = nullIfZero(sum(children(general, "DatiRitenuta").stream()
            .map(withholding -> NationalFormat.decimal(NationalFormat.text(withholding, "ImportoRitenuta")))));
        // With split payment the buyer pays the VAT to the state and not to the seller.
        BigDecimal split = nullIfZero(sum(children(child(body, "DatiBeniServizi"), "DatiRiepilogo").stream()
            .filter(recap -> "S".equals(NationalFormat.text(recap, "EsigibilitaIVA")))
            .map(recap -> NationalFormat.decimal(NationalFormat.text(recap, "Imposta")))));
        BigDecimal deducted = nullIfZero(zeroIfNull(withheld).add(zeroIfNull(split)));
        if (deducted != null) {
            labels.put("app.paid", joined(" + ", withheld == null ? "" : texts.field("DatiRitenuta"),
                split == null ? "" : texts.field("EsigibilitaIVA.S")));
        }
        invoice.setDocumentTotals(new PhloxDocumentTotals()
            .setLineNetTotal(sum(invoice.lines().stream().map(PhloxInvoiceLine::getNetAmount)))
            .setAllowanceTotal(nullIfZero(sum(invoice.documentAllowances().stream().map(PhloxDocumentAllowance::getAmount))))
            .setChargeTotal(nullIfZero(sum(invoice.documentCharges().stream().map(PhloxDocumentCharge::getAmount))))
            .setTaxExclusiveTotal(taxable).setTaxTotal(tax).setTaxInclusiveTotal(total)
            .setPrepaidAmount(deducted).setRoundingAmount(number(general, "Arrotondamento"))
            .setPayableAmount(stated != null || total == null ? stated : total.subtract(zeroIfNull(deducted))));
    }

    // ---- Payment ----

    /** The sum of the payments, or null when the invoice states none. */
    private BigDecimal payment() {
        List<Element> blocks = children(body, "DatiPagamento");
        List<Element> parts = blocks.stream().flatMap(block -> children(block, "DettaglioPagamento").stream()).toList();
        if (parts.isEmpty()) {
            return null;
        }
        PhloxPaymentInstructions payment = new PhloxPaymentInstructions();
        PhloxPaymentTerms terms = new PhloxPaymentTerms();
        List<String> lines = new ArrayList<>();
        for (Element block : blocks) {
            String condition = text(block, "CondizioniPagamento");
            if (!condition.isEmpty()) {
                lines.add(texts.value("CondizioniPagamento", condition));
            }
        }
        Element first = parts.getFirst();
        boolean sameMeans = parts.stream().map(part -> NationalFormat.text(part, "ModalitaPagamento")).distinct().count() == 1;
        if (sameMeans) {
            payment.setPaymentMeansCode(texts.value("ModalitaPagamento", text(first, "ModalitaPagamento")));
        }
        BigDecimal due = BigDecimal.ZERO;
        for (Element part : parts) {
            BigDecimal amount = number(part, "ImportoPagamento");
            due = due.add(zeroIfNull(amount));
            if (parts.size() == 1) {
                invoice.setPaymentDueDate(date(part, "DataScadenzaPagamento"));
            } else {
                String means = text(part, "ModalitaPagamento");
                lines.add(dotted(texts.date(date(part, "DataScadenzaPagamento")), texts.money(amount, invoice.getCurrency()),
                    sameMeans ? "" : texts.value("ModalitaPagamento", means)));
            }
            account(payment, part);
            List<Entry> more = rest(part);
            if (parts.size() == 1) {
                terms(payment.additionalTerms(), more);
            } else if (!more.isEmpty()) {
                lines.set(lines.size() - 1, dotted(lines.getLast(), joined(more)));
            }
        }
        terms.setText(orNull(String.join("\n", lines)));
        invoice.setPaymentInstructions(payment);
        invoice.paymentTerms().add(terms);
        return due;
    }

    private void account(PhloxPaymentInstructions payment, Element part) {
        String iban = text(part, "IBAN");
        if (iban.isEmpty()) {
            return;
        }
        String holder = NationalFormat.text(part, "Beneficiario");
        String bic = NationalFormat.text(part, "BIC");
        PhloxCreditTransfer known = payment.creditTransfers().stream()
            .filter(transfer -> iban.equals(transfer.getAccountIdentifier())).findFirst().orElse(null);
        if (known == null) {
            payment.creditTransfers().add(new PhloxCreditTransfer().setAccountIdentifier(iban)
                .setAccountName(orNull(text(part, "Beneficiario"))).setServiceProviderID(orNull(text(part, "BIC"))));
        } else if (holder.equals(Objects.toString(known.getAccountName(), ""))
            && bic.equals(Objects.toString(known.getServiceProviderID(), ""))) {
            text(part, "Beneficiario");
            text(part, "BIC");
        }
    }

    private void attachments() {
        for (Element element : children(body, "Allegati")) {
            String name = text(element, "NomeAttachment");
            String format = text(element, "FormatoAttachment");
            leaveOut(child(element, "Attachment"));
            invoice.supportingDocuments().add(new PhloxSupportingDocument().setReference(name)
                .setDescription(orNull(dotted(format, text(element, "DescrizioneAttachment"), joined(rest(element))))));
        }
    }
}

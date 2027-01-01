package com.facturxutils.core.internal;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Totals;
import com.facturxutils.core.TestInvoice.VatTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.w3c.dom.Element;

/** Writes a {@link TestInvoice} as a FatturaPA invoice between companies (FPR12), or as its credit note (TD04). */
public final class FatturaPaWriter extends XmlWriter {
    private static final int PAYMENT_DAYS = 30;
    /** The example of the IBAN registry. It belongs to nobody. */
    private static final String EXAMPLE_IBAN = "IT60X0542811101000000123456";
    private static final String FORMAT = "FPR12";

    private final TestInvoice invoice;
    private int lineNumber;

    private FatturaPaWriter(TestInvoice invoice) {
        super(null);
        this.invoice = invoice;
    }

    public static byte[] write(TestInvoice invoice) {
        return new FatturaPaWriter(invoice).write();
    }

    private byte[] write() {
        Element root = root(invoice.format().specification(), "p:FatturaElettronica");
        root.setAttribute("versione", FORMAT);
        header(group(root, "FatturaElettronicaHeader"));
        Element body = group(root, "FatturaElettronicaBody");
        general(group(body, "DatiGenerali"));
        Totals totals = invoice.totals();
        Element goods = group(body, "DatiBeniServizi");
        for (int index = 0; index < invoice.lines().size(); index++) {
            line(goods, index, totals.lineAmounts().get(index));
        }
        invoice.adjustments().stream().filter(change -> change.line() == Adjustment.WHOLE_INVOICE)
            .forEach(change -> wholeInvoice(goods, change));
        for (VatTotal vat : totals.vat()) {
            recapitulation(goods, vat);
        }
        if (!invoice.creditNote() && totals.due().signum() > 0) {
            Element terms = group(body, "DatiPagamento");
            text(terms, "CondizioniPagamento", "TP02");
            Element payment = group(terms, "DettaglioPagamento");
            text(payment, "ModalitaPagamento", "MP05");
            text(payment, "DataScadenzaPagamento", invoice.issueDate().plusDays(PAYMENT_DAYS).toString());
            amount(payment, "ImportoPagamento", totals.due());
            text(payment, "IBAN", EXAMPLE_IBAN);
        }
        return bytes();
    }

    private void header(Element header) {
        Company seller = invoice.country().seller();
        Element transmission = group(header, "DatiTrasmissione");
        taxNumber(transmission, "IdTrasmittente", seller);
        text(transmission, "ProgressivoInvio", "00001");
        text(transmission, "FormatoTrasmissione", FORMAT);
        // The code for a buyer whose channel is not known.
        text(transmission, "CodiceDestinatario", "0000000");
        party(group(header, "CedentePrestatore"), seller, true);
        party(group(header, "CessionarioCommittente"), invoice.country().buyer(), false);
    }

    private void taxNumber(Element parent, String name, Company company) {
        Element number = group(parent, name);
        text(number, "IdPaese", invoice.country().code());
        text(number, "IdCodice", company.legalId());
    }

    private void party(Element party, Company company, boolean seller) {
        Element details = group(party, "DatiAnagrafici");
        taxNumber(details, "IdFiscaleIVA", company);
        text(details, "CodiceFiscale", company.legalId());
        text(group(details, "Anagrafica"), "Denominazione", company.name());
        if (seller) {
            text(details, "RegimeFiscale", "RF01");
        }
        Element address = group(party, "Sede");
        text(address, "Indirizzo", company.street());
        text(address, "CAP", company.postalCode());
        text(address, "Comune", company.city());
        text(address, "Provincia", company.region());
        text(address, "Nazione", invoice.country().code());
    }

    private void general(Element general) {
        Element document = group(general, "DatiGeneraliDocumento");
        text(document, "TipoDocumento", invoice.format().typeCode(invoice.creditNote()));
        text(document, "Divisa", invoice.country().currency());
        text(document, "Data", invoice.issueDate().toString());
        text(document, "Numero", invoice.number());
        amount(document, "ImportoTotaleDocumento", invoice.totals().total());
        if (invoice.creditNote()) {
            Element related = group(general, "DatiFattureCollegate");
            text(related, "IdDocumento", invoice.precedingNumber());
            text(related, "Data", invoice.precedingDate().toString());
        }
    }

    private void line(Element goods, int index, BigDecimal total) {
        Line line = invoice.lines().get(index);
        Element element = group(goods, "DettaglioLinee");
        text(element, "NumeroLinea", Integer.toString(++lineNumber));
        text(element, "Descrizione", line.description());
        amount(element, "Quantita", twoDecimals(line.quantity()));
        text(element, "UnitaMisura", "PZ");
        amount(element, "PrezzoUnitario", twoDecimals(line.netPrice()));
        for (Adjustment change : invoice.adjustments()) {
            if (change.line() == index) {
                Element adjustment = group(element, "ScontoMaggiorazione");
                text(adjustment, "Tipo", change.charge() ? "MG" : "SC");
                // It changes the unit price, so the amount of the whole line is spread over the quantity.
                amount(adjustment, "Importo", change.amount().divide(line.quantity(), 8, RoundingMode.HALF_UP));
            }
        }
        amount(element, "PrezzoTotale", total);
        rate(element, line.vatRate());
    }

    /** ScontoMaggiorazione of the whole document would leave the taxable amount as it is, so this is a line. */
    private void wholeInvoice(Element goods, Adjustment change) {
        Element element = group(goods, "DettaglioLinee");
        text(element, "NumeroLinea", Integer.toString(++lineNumber));
        text(element, "TipoCessionePrestazione", change.charge() ? "AC" : "SC");
        text(element, "Descrizione", change.charge() ? "Freight service" : "Discount");
        BigDecimal amount = change.charge() ? change.amount() : change.amount().negate();
        amount(element, "PrezzoUnitario", amount);
        amount(element, "PrezzoTotale", amount);
        rate(element, change.vatRate());
    }

    private void recapitulation(Element goods, VatTotal vat) {
        Element element = group(goods, "DatiRiepilogo");
        rate(element, vat.rate());
        amount(element, "ImponibileImporto", vat.taxable());
        amount(element, "Imposta", vat.tax());
        if (vat.rate().signum() == 0) {
            text(element, "RiferimentoNormativo", "Operazione esente (test)");
        } else {
            text(element, "EsigibilitaIVA", "I");
        }
    }

    /** A rate of zero needs its reason; N4 is exempt. */
    private void rate(Element parent, BigDecimal rate) {
        amount(parent, "AliquotaIVA", rate.setScale(2));
        if (rate.signum() == 0) {
            text(parent, "Natura", "N4");
        }
    }

    private static BigDecimal twoDecimals(BigDecimal value) {
        return value.scale() < 2 ? value.setScale(2) : value;
    }
}

package com.yougc.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.yougc.dto.InvoiceDtos.InvoiceView;
import com.yougc.enums.InvoiceKind;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * PDF d'une facture de commission ou d'un relevé. En français (langue des documents fiscaux tunisiens) et en polices
 * Latin : un nom en arabe ne s'y imprimerait pas ; les montants sont écrits sans séparateur de milliers (aucun
 * caractère spécial dans le PDF).
 */
final class InvoicePdf {

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
    private static final Font H2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
    private static final Font BODY = FontFactory.getFont(FontFactory.HELVETICA, 10);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 8);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("Africa/Tunis"));

    private InvoicePdf() {
    }

    static byte[] render(InvoiceView v) {
        boolean invoice = v.kind() == InvoiceKind.COMMISSION_INVOICE;
        boolean certificate = v.kind() == InvoiceKind.WITHHOLDING_CERTIFICATE;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 54, 54, 54, 54);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(invoice ? "FACTURE" : certificate ? "CERTIFICAT DE RETENUE A LA SOURCE" : "RELEVE DE PAIEMENT", TITLE));
            doc.add(new Paragraph("N° " + v.number() + " - " + DATE.format(v.issuedAt()), BODY));
            doc.add(new Paragraph(" "));
            doc.add(party("Emetteur", v.issuerName(), v.issuerTaxId(), null));
            doc.add(new Paragraph(" "));
            doc.add(party("Destinataire", v.recipientName(), v.recipientTaxId(), v.recipientAddress()));
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph(v.description(), BODY));
            doc.add(new Paragraph(" "));
            PdfPTable table = invoice ? invoiceTable(v) : certificate ? certificateTable(v) : statementTable(v);
            table.setWidthPercentage(100);
            doc.add(table);
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph(invoice
                    ? "Commission retenue sur la part du createur a la liberation des fonds (montant TTC, TVA incluse)."
                    : certificate
                    ? "Retenue a la source operee sur le versement ci-dessus. Le reversement a l'administration fiscale est effectue par l'emetteur."
                    : "Document non fiscal : il recapitule le paiement recu et ne remplace pas la facture du createur a la marque.",
                    SMALL));
        } catch (DocumentException e) {
            throw new IllegalStateException("Could not build the invoice PDF", e);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    private static Paragraph party(String label, String name, String taxId, String address) {
        Paragraph p = new Paragraph(label + "\n", H2);
        p.add(new Phrase(name == null ? "" : name, BODY));
        if (taxId != null && !taxId.isBlank()) {
            p.add(new Phrase("\nMatricule fiscal : " + taxId, BODY));
        }
        if (address != null && !address.isBlank()) {
            p.add(new Phrase("\n" + address, BODY));
        }
        return p;
    }

    private static PdfPTable invoiceTable(InvoiceView v) {
        PdfPTable t = new PdfPTable(new float[]{4, 2, 2, 2});
        header(t, "Designation", "Montant HT", "TVA " + trim(v.vatPercent()) + " %", "Montant TTC");
        row(t, "Commission de la plateforme", money(v.commissionHt(), v.currency()),
                money(v.vatAmount(), v.currency()), money(v.commissionTtc(), v.currency()));
        return t;
    }

    private static PdfPTable statementTable(InvoiceView v) {
        if (v.withholdingAmount().signum() > 0) {
            PdfPTable t = new PdfPTable(new float[]{3, 3, 3, 3});
            header(t, "Montant de la prestation", "Commission (TTC)", "Retenue a la source", "Montant verse");
            row(t, money(v.gross(), v.currency()), money(v.commissionTtc(), v.currency()),
                    money(v.withholdingAmount(), v.currency()), money(v.netPaid(), v.currency()));
            return t;
        }
        PdfPTable t = new PdfPTable(new float[]{3, 3, 3});
        header(t, "Montant de la prestation", "Commission (TTC)", "Montant verse");
        row(t, money(v.gross(), v.currency()), money(v.commissionTtc(), v.currency()), money(v.netPaid(), v.currency()));
        return t;
    }

    private static PdfPTable certificateTable(InvoiceView v) {
        PdfPTable t = new PdfPTable(new float[]{3, 2, 3, 3});
        header(t, "Montant de la prestation", "Taux", "Retenue a la source", "Montant verse");
        row(t, money(v.gross(), v.currency()), trim(v.withholdingPercent()) + " %",
                money(v.withholdingAmount(), v.currency()), money(v.netPaid(), v.currency()));
        return t;
    }

    private static void header(PdfPTable t, String... labels) {
        for (String l : labels) {
            PdfPCell c = new PdfPCell(new Phrase(l, H2));
            c.setHorizontalAlignment(Element.ALIGN_LEFT);
            t.addCell(c);
        }
    }

    private static void row(PdfPTable t, String... values) {
        for (String s : values) {
            t.addCell(new PdfPCell(new Phrase(s, BODY)));
        }
    }

    static String money(BigDecimal amount, String currency) {
        return amount.toPlainString() + " " + currency;
    }

    private static String trim(BigDecimal percent) {
        return percent.stripTrailingZeros().toPlainString();
    }
}

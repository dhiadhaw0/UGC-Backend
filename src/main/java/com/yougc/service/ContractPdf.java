package com.yougc.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import com.yougc.dto.ContractDtos.ContractView;

import java.io.ByteArrayOutputStream;

/** PDF d'un contrat : texte, signatures et empreinte. Polices Latin (français, anglais) : pas d'arabe dans un PDF. */
final class ContractPdf {

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15);
    private static final Font H2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10);
    private static final Font BODY = FontFactory.getFont(FontFactory.HELVETICA, 10);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 8);

    private ContractPdf() {
    }

    static byte[] render(ContractView c) {
        boolean fr = !"en".equals(c.language());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 54, 54, 54, 54);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(c.title(), TITLE));
            doc.add(new Paragraph((fr ? "Version " : "Version ") + c.version() + " - " + c.status(), SMALL));
            doc.add(new Paragraph(" "));
            for (String paragraph : c.body().split("\n")) {
                doc.add(new Paragraph(paragraph.isEmpty() ? " " : paragraph, BODY));
            }
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph(fr ? "Signatures" : "Signatures", H2));
            if (c.signatures().isEmpty()) {
                doc.add(new Paragraph(fr ? "Aucune signature pour l'instant." : "No signature yet.", BODY));
            }
            for (var s : c.signatures()) {
                doc.add(new Paragraph(
                        (s.role().equals("BRAND") ? (fr ? "Marque : " : "Brand: ") : (fr ? "Créateur : " : "Creator: "))
                                + s.signedName() + " - " + s.signedAt(), BODY));
            }
            if (c.contentHash() != null) {
                doc.add(new Paragraph((fr ? "Empreinte SHA-256 du contenu signé : " : "SHA-256 fingerprint of the signed content: ")
                        + c.contentHash(), SMALL));
            }
            doc.add(new Paragraph(fr
                    ? "Acceptation électronique simple (nom saisi, date, empreinte). Ce n'est pas une signature électronique qualifiée."
                    : "Simple electronic acceptance (typed name, date, fingerprint). This is not a qualified electronic signature.", SMALL));
        } catch (DocumentException e) {
            throw new IllegalStateException("Could not build the contract PDF", e);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }
}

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
import com.yougc.dto.Actor;
import com.yougc.dto.UgcDtos.CampaignInsightsView;
import com.yougc.dto.UgcDtos.CreatorInsightRow;
import com.yougc.entity.UgcCampaign;
import com.yougc.exception.ApiException;
import com.yougc.util.CsvReport;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** Rapport de campagne (M13) : export CSV (tableur) et PDF (à envoyer), calculés à partir des mêmes chiffres que l'API. */
@Service
public class CampaignReportService {

    public enum Format {
        PDF("application/pdf", "pdf"), CSV("text/csv; charset=UTF-8", "csv");

        private final String contentType;
        private final String extension;

        Format(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }

        public static Format parse(String value) {
            for (Format f : values()) {
                if (f.name().equalsIgnoreCase(value == null ? "" : value.trim())) {
                    return f;
                }
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "format must be pdf or csv");
        }
    }

    public record Report(String contentType, String filename, byte[] content) {
    }

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
    private static final Font H2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11);
    private static final Font BODY = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Font HEAD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
    private static final Font CELL = FontFactory.getFont(FontFactory.HELVETICA, 8);

    private final AnalyticsService analytics;
    private final UgcCampaignService campaigns;
    private final Clock clock;

    public CampaignReportService(AnalyticsService analytics, UgcCampaignService campaigns, Clock clock) {
        this.analytics = analytics;
        this.campaigns = campaigns;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Report report(Actor actor, UUID campaignId, Format format) {
        UgcCampaign campaign = campaigns.brandCampaign(actor, campaignId);
        CampaignInsightsView data = analytics.campaignInsights(actor, campaignId);
        byte[] bytes = format == Format.CSV ? csv(data) : pdf(campaign, data);
        return new Report(format.contentType, "campaign-report-" + campaignId + "." + format.extension, bytes);
    }

    // ------------------------------------------------------------------ CSV

    static byte[] csv(CampaignInsightsView d) {
        CsvReport csv = new CsvReport();
        csv.row(List.of("rank", "creator", "status", "price", "views", "likes", "comments", "shares", "saves", "engagementRate",
                "cpm", "estimatedViews", "postUrl", "source"));
        for (CreatorInsightRow r : d.ranking()) {
            csv.row(List.of(CsvReport.number(r.rank()), r.displayName() == null ? "" : r.displayName(), r.status().name(),
                    CsvReport.number(r.price()), CsvReport.number(r.views()), CsvReport.number(r.likes()), CsvReport.number(r.comments()),
                    CsvReport.number(r.shares()), CsvReport.number(r.saves()), CsvReport.number(r.engagementRate()),
                    CsvReport.number(r.cpm()), CsvReport.number(r.estimatedViews()), r.postUrl() == null ? "" : r.postUrl(),
                    CsvReport.number(r.source())));
        }
        csv.row(List.of("TOTAL", d.creatorsReporting() + "/" + d.creatorsTotal() + " reporting", "", CsvReport.number(d.reportedSpend()),
                CsvReport.number(d.views()), CsvReport.number(d.likes()), CsvReport.number(d.comments()), CsvReport.number(d.shares()),
                CsvReport.number(d.saves()), CsvReport.number(d.engagementRate()), CsvReport.number(d.cpm()), "", "", ""));
        return csv.bytes();
    }

    // ------------------------------------------------------------------ PDF

    private byte[] pdf(UgcCampaign campaign, CampaignInsightsView d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4.rotate(), 36, 36, 36, 36);
        try {
            PdfWriter.getInstance(doc, out);
            doc.addTitle("Campaign report - " + safe(campaign.getName()));
            doc.addCreator("YouGC");
            doc.open();
            doc.add(new Paragraph("Rapport de campagne", TITLE));
            doc.add(new Paragraph(safe(campaign.getName()), H2));
            doc.add(new Paragraph("Objectif : " + campaign.getObjective() + "  -  Statut : " + campaign.getStatus() + "  -  Produit : "
                    + safe(campaign.getProductType()) + "  -  Édité le " + LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC), BODY));
            doc.add(new Paragraph(" "));

            PdfPTable kpis = new PdfPTable(new float[]{2, 1});
            kpi(kpis, "Créateurs ayant publié", d.creatorsReporting() + " / " + d.creatorsTotal());
            kpi(kpis, "Vues", String.valueOf(d.views()));
            kpi(kpis, "Interactions (likes, commentaires, partages, saves)", String.valueOf(d.likes() + d.comments() + d.shares() + d.saves()));
            kpi(kpis, "Taux d'engagement", percent(d.engagementRate()));
            kpi(kpis, "Coût des créateurs ayant publié (EUR)", String.valueOf(d.reportedSpend()));
            kpi(kpis, "CPM (EUR pour 1 000 vues)", d.cpm() == null ? "-" : d.cpm().toPlainString());
            kpi(kpis, "Valeur média estimée (CPM de référence " + d.benchmarkCpm() + " EUR)", String.valueOf(d.estimatedMediaValue()));
            kpi(kpis, "ROI estimé", d.roi() == null ? "-" : percent(d.roi()));
            kpi(kpis, "Reach cible atteint", d.reachAchievedPercent() == null ? "-" : d.reachAchievedPercent() + " %");
            kpis.setWidthPercentage(60);
            kpis.setHorizontalAlignment(Element.ALIGN_LEFT);
            doc.add(kpis);
            doc.add(new Paragraph(" "));

            doc.add(new Paragraph("Classement des créateurs", H2));
            PdfPTable table = new PdfPTable(new float[]{0.6f, 2.4f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 0.9f});
            table.setWidthPercentage(100);
            for (String h : List.of("#", "Créateur", "Statut", "Prix", "Vues", "Likes", "Comm.", "Partages", "Engagement", "CPM")) {
                PdfPCell cell = new PdfPCell(new Phrase(h, HEAD));
                cell.setBackgroundColor(new Color(0x33, 0x33, 0x66));
                table.addCell(cell);
            }
            for (CreatorInsightRow r : d.ranking()) {
                table.addCell(cell(r.rank() == null ? "-" : r.rank().toString()));
                table.addCell(cell(safe(r.displayName())));
                table.addCell(cell(r.status().name()));
                table.addCell(cell(String.valueOf(r.price())));
                table.addCell(cell(r.views() == null ? "-" : r.views().toString()));
                table.addCell(cell(r.likes() == null ? "-" : r.likes().toString()));
                table.addCell(cell(r.comments() == null ? "-" : r.comments().toString()));
                table.addCell(cell(r.shares() == null ? "-" : r.shares().toString()));
                table.addCell(cell(r.engagementRate() == null ? "-" : percent(r.engagementRate())));
                table.addCell(cell(r.cpm() == null ? "-" : r.cpm().toPlainString()));
            }
            doc.add(table);
            doc.add(new Paragraph("Chiffres saisis manuellement (source MANUAL) tant qu'aucune collecte par API n'est branchée. "
                    + "Le ROI compare la valeur média estimée au coût des créateurs ayant publié.", CELL));
        } catch (DocumentException e) {
            throw new IllegalStateException("Could not build the PDF report", e);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
        return out.toByteArray();
    }

    private static void kpi(PdfPTable table, String label, String value) {
        table.addCell(cell(label));
        table.addCell(cell(value));
    }

    private static PdfPCell cell(String text) {
        return new PdfPCell(new Phrase(text, CELL));
    }

    private static String percent(java.math.BigDecimal ratio) {
        return ratio.multiply(java.math.BigDecimal.valueOf(100)).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " %";
    }

    /** Texte saisi par un utilisateur : caractères de contrôle retirés (le PDF ne les encode pas). */
    private static String safe(String value) {
        return value == null ? "" : value.replaceAll("\\p{Cntrl}", " ").trim();
    }
}

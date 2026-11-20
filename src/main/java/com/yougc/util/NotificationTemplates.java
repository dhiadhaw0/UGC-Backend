package com.yougc.util;

import com.yougc.enums.NotificationType;

import java.util.EnumMap;
import java.util.Map;

/** Modèles de messages FR et EN des notifications. {@code {detail}} est remplacé par le détail fourni (ou vide). */
public final class NotificationTemplates {

    public record Rendered(String title, String body) {
    }

    private record Text(String titleFr, String bodyFr, String titleEn, String bodyEn) {
    }

    private static final Map<NotificationType, Text> TEXTS = new EnumMap<>(NotificationType.class);

    static {
        TEXTS.put(NotificationType.BOOKING_INVITATION, new Text(
                "Nouvelle offre", "Vous êtes invité(e) sur une nouvelle production. Répondez avant l'échéance. {detail}",
                "New offer", "You have been invited to a new production. Please answer before the deadline. {detail}"));
        TEXTS.put(NotificationType.ALL_MEMBERS_ACCEPTED, new Text(
                "Équipe complète", "Tous les créateurs ont accepté : vous pouvez procéder au paiement. {detail}",
                "Team complete", "Every creator accepted: you can now proceed to payment. {detail}"));
        TEXTS.put(NotificationType.MEMBER_DECLINED, new Text(
                "Un créateur a refusé", "Un créateur n'est pas disponible. {detail}",
                "A creator declined", "A creator is not available. {detail}"));
        TEXTS.put(NotificationType.BOOKING_CONFIRMED, new Text(
                "Réservation confirmée", "La réservation est confirmée et la conversation d'équipe est ouverte. {detail}",
                "Booking confirmed", "The booking is confirmed and the team conversation is open. {detail}"));
        TEXTS.put(NotificationType.BOOKING_CANCELLED, new Text(
                "Réservation annulée", "La réservation a été annulée. {detail}",
                "Booking cancelled", "The booking was cancelled. {detail}"));
        TEXTS.put(NotificationType.NEW_MESSAGE, new Text(
                "Nouveau message", "{detail}", "New message", "{detail}"));
        TEXTS.put(NotificationType.DELIVERABLE_TO_REVIEW, new Text(
                "Livrable à valider", "Un créateur a livré ses fichiers : relisez-les et validez ou demandez une révision. {detail}",
                "Deliverable to review", "A creator delivered files: review them and approve or request a revision. {detail}"));
        TEXTS.put(NotificationType.DELIVERABLE_APPROVED, new Text(
                "Livrable approuvé", "Votre livrable a été approuvé. {detail}",
                "Deliverable approved", "Your deliverable was approved. {detail}"));
        TEXTS.put(NotificationType.REVISION_REQUESTED, new Text(
                "Révision demandée", "La marque demande une révision de votre livrable. {detail}",
                "Revision requested", "The brand requested a revision of your deliverable. {detail}"));
        TEXTS.put(NotificationType.PAYMENT_RELEASED, new Text(
                "Paiement libéré", "Votre paiement a été libéré vers votre compte. {detail}",
                "Payment released", "Your payment was released to your account. {detail}"));
        TEXTS.put(NotificationType.PAYMENT_REFUNDED, new Text(
                "Remboursement effectué", "Un remboursement a été effectué. {detail}",
                "Refund issued", "A refund was issued. {detail}"));
        TEXTS.put(NotificationType.DEADLINE_REMINDER, new Text(
                "Échéance proche", "Il vous reste peu de temps pour livrer. {detail}",
                "Deadline approaching", "You have little time left to deliver. {detail}"));
        TEXTS.put(NotificationType.DISPUTE_OPENED, new Text(
                "Litige ouvert", "Un litige a été ouvert : les fonds sont gelés jusqu'à la décision. {detail}",
                "Dispute opened", "A dispute was opened: funds are frozen until a decision is made. {detail}"));
        TEXTS.put(NotificationType.DISPUTE_RESOLVED, new Text(
                "Litige résolu", "Le litige a été tranché. {detail}",
                "Dispute resolved", "The dispute has been resolved. {detail}"));
        TEXTS.put(NotificationType.CREATOR_VERIFIED, new Text(
                "Profil validé", "Votre profil créateur est validé : vous pouvez recevoir des offres. {detail}",
                "Profile verified", "Your creator profile is verified: you can now receive offers. {detail}"));
        TEXTS.put(NotificationType.CREATOR_REJECTED, new Text(
                "Profil refusé", "Votre profil créateur n'a pas été validé. {detail}",
                "Profile rejected", "Your creator profile was not verified. {detail}"));
        TEXTS.put(NotificationType.REVIEW_RECEIVED, new Text(
                "Nouvel avis", "Vous avez reçu un avis. {detail}", "New review", "You received a review. {detail}"));
        TEXTS.put(NotificationType.UGC_OFFER, new Text(
                "Nouvelle offre de campagne", "Une marque vous propose de rejoindre une campagne UGC. Répondez avant l'échéance. {detail}",
                "New campaign offer", "A brand invites you to join a UGC campaign. Please answer before the deadline. {detail}"));
        TEXTS.put(NotificationType.UGC_OFFER_ACCEPTED, new Text(
                "Offre acceptée", "Un créateur a accepté votre offre de campagne. {detail}",
                "Offer accepted", "A creator accepted your campaign offer. {detail}"));
        TEXTS.put(NotificationType.UGC_OFFER_DECLINED, new Text(
                "Offre refusée", "Un créateur a refusé votre offre de campagne ; un remplaçant est recherché. {detail}",
                "Offer declined", "A creator declined your campaign offer; a replacement is being looked for. {detail}"));
        TEXTS.put(NotificationType.UGC_CAMPAIGN_ACTIVE, new Text(
                "Campagne lancée", "La campagne est financée et démarre : consultez le brief et livrez avant l'échéance. {detail}",
                "Campaign started", "The campaign is funded and starts: read the brief and deliver before the deadline. {detail}"));
        TEXTS.put(NotificationType.UGC_CAMPAIGN_CANCELLED, new Text(
                "Campagne annulée", "La campagne a été annulée. {detail}",
                "Campaign cancelled", "The campaign was cancelled. {detail}"));
        TEXTS.put(NotificationType.UGC_PRODUCT_SHIPPED, new Text(
                "Produit expédié", "Votre produit a été expédié. Confirmez la réception dès qu'il arrive : le délai de livraison court à ce moment. {detail}",
                "Product shipped", "Your product was shipped. Confirm reception when it arrives: the delivery deadline starts then. {detail}"));
        TEXTS.put(NotificationType.UGC_DELIVERABLE_SUBMITTED, new Text(
                "Contenu à valider", "Un créateur a envoyé un contenu : validez-le ou demandez une révision. {detail}",
                "Content to review", "A creator sent a content: approve it or request a revision. {detail}"));
        TEXTS.put(NotificationType.UGC_DELIVERABLE_APPROVED, new Text(
                "Contenu approuvé", "Votre contenu a été approuvé. {detail}",
                "Content approved", "Your content was approved. {detail}"));
        TEXTS.put(NotificationType.UGC_REVISION_REQUESTED, new Text(
                "Révision demandée", "La marque demande une révision de votre contenu. {detail}",
                "Revision requested", "The brand requested a revision of your content. {detail}"));
        TEXTS.put(NotificationType.FILE_REJECTED, new Text(
                "Fichier refusé", "Un de vos fichiers a été bloqué par l'analyse antivirus et supprimé. Envoyez-en une version saine. {detail}",
                "File rejected", "One of your files was blocked by the antivirus scan and deleted. Please upload a clean version. {detail}"));
        TEXTS.put(NotificationType.SOCIAL_CONNECTION_EXPIRED, new Text(
                "Reconnectez votre compte", "L'accès à votre compte {detail} a expiré : reconnectez-le pour que les statistiques de vos publications soient relevées automatiquement.",
                "Reconnect your account", "Access to your {detail} account expired: reconnect it so your posts' statistics keep being collected automatically."));
        TEXTS.put(NotificationType.UGC_CREATOR_REMOVED, new Text(
                "Retiré de la campagne", "Vous avez été retiré(e) de la campagne : votre part en séquestre a été remboursée à la marque. {detail}",
                "Removed from the campaign", "You were removed from the campaign: your share held in escrow was refunded to the brand. {detail}"));
        TEXTS.put(NotificationType.CONTENT_REMOVED, new Text(
                "Contenu retiré", "Un de vos contenus a été retiré par la modération. Motif : {detail}",
                "Content removed", "One of your contents was removed by a moderator. Reason: {detail}"));
        TEXTS.put(NotificationType.REPORT_RESOLVED, new Text(
                "Signalement traité", "Votre signalement a été examiné par la modération. Merci de votre aide. {detail}",
                "Report reviewed", "Your report was reviewed by a moderator. Thank you for your help. {detail}"));
    }

    private NotificationTemplates() {
    }

    /** @param locale « fr » ou « en » (toute autre valeur : français) */
    public static Rendered render(NotificationType type, String locale, String detail) {
        Text t = TEXTS.get(type);
        boolean en = "en".equalsIgnoreCase(locale);
        String d = detail == null ? "" : detail;
        return new Rendered((en ? t.titleEn() : t.titleFr()).replace("{detail}", d).trim(),
                (en ? t.bodyEn() : t.bodyFr()).replace("{detail}", d).trim());
    }

    /** Tous les types doivent avoir un modèle dans les deux langues. */
    public static boolean covers(NotificationType type) {
        return TEXTS.containsKey(type);
    }
}

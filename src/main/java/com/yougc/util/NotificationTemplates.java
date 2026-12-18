package com.yougc.util;

import com.yougc.enums.NotificationType;

import java.util.EnumMap;
import java.util.Map;

/** Modèles de messages FR, EN et AR des notifications. {@code {detail}} est remplacé par le détail fourni (ou vide). */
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
        TEXTS.put(NotificationType.JOB_APPLICATION_RECEIVED, new Text(
                "Nouvelle candidature", "Un créateur a postulé à votre mission. Comparez les candidatures et retenez la meilleure. {detail}",
                "New application", "A creator applied to your job. Compare the applications and pick the best one. {detail}"));
        TEXTS.put(NotificationType.JOB_APPLICATION_ACCEPTED, new Text(
                "Candidature retenue", "Votre candidature est retenue : la marque va régler la réservation, puis vous pourrez commencer. {detail}",
                "Application accepted", "Your application was accepted: the brand will now pay the booking, then you can start. {detail}"));
        TEXTS.put(NotificationType.JOB_APPLICATION_REJECTED, new Text(
                "Candidature non retenue", "Votre candidature n'a pas été retenue pour cette mission. {detail}",
                "Application not selected", "Your application was not selected for this job. {detail}"));
        TEXTS.put(NotificationType.AGENCY_INVITATION, new Text(
                "Invitation à rejoindre une agence", "Un créateur vous invite à rejoindre son agence. Acceptez ou refusez depuis l'application. {detail}",
                "Invitation to join an agency", "A creator invites you to join their agency. Accept or decline from the app. {detail}"));
        TEXTS.put(NotificationType.MILESTONE_SUBMITTED, new Text(
                "Jalon soumis", "Le jalon « {detail} » est soumis : approuvez-le ou demandez des changements depuis le tableau du projet.",
                "Milestone submitted", "The milestone \"{detail}\" was submitted: approve it or request changes from the project board."));
        TEXTS.put(NotificationType.MILESTONE_APPROVED, new Text(
                "Jalon approuvé", "La marque a approuvé le jalon « {detail} ».",
                "Milestone approved", "The brand approved the milestone \"{detail}\"."));
        TEXTS.put(NotificationType.MILESTONE_CHANGES_REQUESTED, new Text(
                "Changements demandés", "La marque demande des changements sur le jalon « {detail} » : lisez son message dans le fil du jalon.",
                "Changes requested", "The brand requested changes on the milestone \"{detail}\": read its message in the milestone thread."));
        TEXTS.put(NotificationType.TASK_ASSIGNED, new Text(
                "Nouvelle tâche", "Une tâche vous est assignée : « {detail} ».",
                "New task", "A task was assigned to you: \"{detail}\"."));
        TEXTS.put(NotificationType.PROJECT_REMINDER, new Text(
                "Échéance proche", "« {detail} » arrive à échéance (demain ou déjà dépassée).",
                "Deadline approaching", "\"{detail}\" is due (tomorrow or already overdue)."));
        TEXTS.put(NotificationType.PROJECT_FILE_UPLOADED, new Text(
                "Nouveau fichier de projet", "Un fichier a été ajouté ou mis à jour dans le projet : « {detail} ».",
                "New project file", "A file was added or updated in the project: \"{detail}\"."));
        TEXTS.put(NotificationType.FILE_COMMENT, new Text(
                "Nouveau commentaire sur un fichier", "Quelqu'un a commenté « {detail} » : ouvrez le fichier pour lire le commentaire.",
                "New comment on a file", "Someone commented on \"{detail}\": open the file to read the comment."));
        TEXTS.put(NotificationType.CONTRACT_PROPOSED, new Text(
                "Contrat à signer", "La marque vous propose un contrat de cession de droits : « {detail} ». Lisez-le, puis signez ou refusez-le.",
                "Contract to sign", "The brand proposes a rights licence contract: \"{detail}\". Read it, then sign or decline it."));
        TEXTS.put(NotificationType.CONTRACT_SIGNED, new Text(
                "Contrat signé", "Le contrat « {detail} » est signé par les deux parties.",
                "Contract signed", "The contract \"{detail}\" is signed by both parties."));
        TEXTS.put(NotificationType.CONTRACT_DECLINED, new Text(
                "Contrat refusé", "Le créateur a refusé le contrat « {detail} » : lisez son motif et proposez une nouvelle version.",
                "Contract declined", "The creator declined the contract \"{detail}\": read the reason and propose a new version."));
        TEXTS.put(NotificationType.MEETING_INVITED, new Text(
                "Invitation à un rendez-vous", "Vous êtes invité(e) au rendez-vous « {detail} ». Répondez depuis l'application.",
                "Meeting invitation", "You are invited to the meeting \"{detail}\". Reply from the app."));
        TEXTS.put(NotificationType.MEETING_UPDATED, new Text(
                "Rendez-vous modifié", "Le rendez-vous « {detail} » a changé (horaire ou détails) : confirmez votre présence.",
                "Meeting updated", "The meeting \"{detail}\" changed (time or details): confirm your attendance."));
        TEXTS.put(NotificationType.MEETING_CANCELLED, new Text(
                "Rendez-vous annulé", "Le rendez-vous « {detail} » est annulé.",
                "Meeting cancelled", "The meeting \"{detail}\" is cancelled."));
        TEXTS.put(NotificationType.MEETING_REMINDER, new Text(
                "Rendez-vous dans une heure", "« {detail} » commence dans moins d'une heure : le lien de visio vous attend dans l'application.",
                "Meeting in an hour", "\"{detail}\" starts in less than an hour: the video link is waiting in the app."));
        TEXTS.put(NotificationType.WITHDRAWAL_PAID, new Text(
                "Retrait effectué", "Votre retrait de {detail} a été viré sur votre compte bancaire. Comptez le délai de votre banque.",
                "Withdrawal sent", "Your withdrawal of {detail} was transferred to your bank account. Allow for your bank's processing time."));
        TEXTS.put(NotificationType.WITHDRAWAL_REJECTED, new Text(
                "Retrait refusé", "Votre demande de retrait n'a pas pu être traitée : {detail}. Le montant est revenu sur votre solde.",
                "Withdrawal declined", "Your withdrawal request could not be processed: {detail}. The amount is back in your balance."));
        TEXTS.put(NotificationType.GRATUITY_RECEIVED, new Text(
                "Vous avez reçu un pourboire", "Une marque vous remercie : {detail}. Le montant vous a été versé.",
                "You received a tip", "A brand thanks you: {detail}. The amount has been paid to you."));
        TEXTS.put(NotificationType.RETAINER_PROPOSED, new Text(
                "Engagement mensuel proposé", "Une marque vous propose un engagement mensuel : « {detail} ». Acceptez ou refusez dans l'application.",
                "Monthly retainer proposed", "A brand proposes a monthly retainer: \"{detail}\". Accept or decline in the app."));
        TEXTS.put(NotificationType.RETAINER_ACCEPTED, new Text(
                "Engagement accepté", "Le créateur a accepté l'engagement « {detail} » : une réservation à payer est créée chaque mois.",
                "Retainer accepted", "The creator accepted the retainer \"{detail}\": a booking to pay is created every month."));
        TEXTS.put(NotificationType.RETAINER_DECLINED, new Text(
                "Engagement refusé", "Le créateur a refusé l'engagement « {detail} ».",
                "Retainer declined", "The creator declined the retainer \"{detail}\"."));
        TEXTS.put(NotificationType.RETAINER_ENDED, new Text(
                "Engagement terminé", "L'engagement « {detail} » est terminé : plus aucune réservation ne sera créée.",
                "Retainer ended", "The retainer \"{detail}\" has ended: no more bookings will be created."));
        TEXTS.put(NotificationType.RETAINER_CYCLE_DUE, new Text(
                "Mensualité à payer", "La réservation du mois pour « {detail} » est créée : payez-la pour que le créateur démarre.",
                "Monthly booking to pay", "This month's booking for \"{detail}\" is created: pay it so the creator can start."));
        TEXTS.put(NotificationType.SUBSCRIPTION_ACTIVATED, new Text(
                "Abonnement activé", "Votre formule « {detail} » est active : sa commission s'applique à vos prochains paiements.",
                "Subscription active", "Your plan \"{detail}\" is active: its commission applies to your next payments."));
        TEXTS.put(NotificationType.SUBSCRIPTION_EXPIRING, new Text(
                "Abonnement bientôt terminé", "Votre formule « {detail} » se termine bientôt. Renouvelez-la pour garder sa commission.",
                "Subscription ending soon", "Your plan \"{detail}\" ends soon. Renew it to keep its commission."));
        TEXTS.put(NotificationType.SUBSCRIPTION_EXPIRED, new Text(
                "Abonnement terminé", "Votre formule « {detail} » est terminée : la commission standard s'applique de nouveau.",
                "Subscription ended", "Your plan \"{detail}\" has ended: the standard commission applies again."));
        TEXTS.put(NotificationType.SUPPORT_REPLY, new Text(
                "Réponse du support", "L'équipe a répondu à votre demande « {detail} ».",
                "Support reply", "The team replied to your request \"{detail}\"."));
        TEXTS.put(NotificationType.REFERRAL_REWARDED, new Text(
                "Parrainage récompensé", "Une commission réduite s'applique à vos prochains paiements. Voyez « Offres et parrainage ».",
                "Referral rewarded", "A reduced commission applies to your next payments. See \"Offers and referrals\"."));
        TEXTS.put(NotificationType.QUOTE_EXPIRED, new Text(
                "Offre expirée", "La validité de l'offre pour « {detail} » est dépassée. Le créateur peut en faire une nouvelle.",
                "Offer expired", "The offer for \"{detail}\" is no longer valid. The creator can send a new one."));
        TEXTS.put(NotificationType.WITHDRAWAL_REQUESTED, new Text(
                "Retrait à traiter", "Un créateur demande un retrait. Consultez la file « Retraits ». {detail}",
                "Withdrawal to process", "A creator requested a withdrawal. See the \"Withdrawals\" queue. {detail}"));
        TEXTS.put(NotificationType.GIG_ORDER_RECEIVED, new Text(
                "Nouvelle commande", "Une marque a commandé votre service. Le paiement suit, puis la production peut démarrer. {detail}",
                "New order", "A brand ordered your service. Payment follows, then production can start. {detail}"));
        TEXTS.put(NotificationType.QUOTE_REQUESTED, new Text(
                "Demande de devis", "Une marque vous demande un devis. Lisez sa demande, discutez-en et chiffrez votre offre. {detail}",
                "Quote request", "A brand asks you for a quote. Read the request, discuss it and send your offer. {detail}"));
        TEXTS.put(NotificationType.QUOTE_OFFERED, new Text(
                "Offre reçue", "Un créateur a chiffré votre demande de devis. Acceptez l'offre ou poursuivez la discussion. {detail}",
                "Offer received", "A creator priced your quote request. Accept the offer or keep discussing. {detail}"));
        TEXTS.put(NotificationType.QUOTE_ACCEPTED, new Text(
                "Devis accepté", "Votre offre est acceptée : la marque va régler la réservation, puis vous pourrez commencer. {detail}",
                "Quote accepted", "Your offer was accepted: the brand will now pay the booking, then you can start. {detail}"));
        TEXTS.put(NotificationType.QUOTE_DECLINED, new Text(
                "Devis clos", "Le devis a été décliné ou retiré. {detail}",
                "Quote closed", "The quote was declined or withdrawn. {detail}"));
    }

    /** Arabe standard : {titre, corps}. Un type sans texte arabe retombe sur le français (jamais de notification vide). */
    private static final Map<NotificationType, String[]> AR = new EnumMap<>(NotificationType.class);

    static {
        AR.put(NotificationType.BOOKING_INVITATION, new String[]{"عرض جديد",
                "تمت دعوتك إلى إنتاج جديد. يرجى الرد قبل الموعد النهائي. {detail}"});
        AR.put(NotificationType.ALL_MEMBERS_ACCEPTED, new String[]{"اكتمل الفريق",
                "وافق جميع المبدعين: يمكنك الآن المتابعة إلى الدفع. {detail}"});
        AR.put(NotificationType.MEMBER_DECLINED, new String[]{"اعتذر أحد المبدعين",
                "أحد المبدعين غير متاح. {detail}"});
        AR.put(NotificationType.BOOKING_CONFIRMED, new String[]{"تم تأكيد الحجز",
                "تم تأكيد الحجز وفُتحت محادثة الفريق. {detail}"});
        AR.put(NotificationType.BOOKING_CANCELLED, new String[]{"تم إلغاء الحجز",
                "تم إلغاء الحجز. {detail}"});
        AR.put(NotificationType.NEW_MESSAGE, new String[]{"رسالة جديدة", "{detail}"});
        AR.put(NotificationType.DELIVERABLE_TO_REVIEW, new String[]{"ملفات بانتظار المراجعة",
                "سلّم أحد المبدعين ملفاته: راجعها ثم اعتمدها أو اطلب تعديلًا. {detail}"});
        AR.put(NotificationType.DELIVERABLE_APPROVED, new String[]{"تم اعتماد التسليم",
                "تم اعتماد ما سلّمته. {detail}"});
        AR.put(NotificationType.REVISION_REQUESTED, new String[]{"طلب تعديل",
                "تطلب العلامة التجارية تعديل ما سلّمته. {detail}"});
        AR.put(NotificationType.PAYMENT_RELEASED, new String[]{"تم تحرير الدفعة",
                "تم تحرير دفعتك إلى حسابك. {detail}"});
        AR.put(NotificationType.PAYMENT_REFUNDED, new String[]{"تم استرداد المبلغ",
                "تم إجراء عملية استرداد. {detail}"});
        AR.put(NotificationType.DEADLINE_REMINDER, new String[]{"اقترب الموعد النهائي",
                "بقي لديك وقت قصير للتسليم. {detail}"});
        AR.put(NotificationType.DISPUTE_OPENED, new String[]{"تم فتح نزاع",
                "تم فتح نزاع: الأموال مجمّدة إلى حين صدور القرار. {detail}"});
        AR.put(NotificationType.DISPUTE_RESOLVED, new String[]{"تم حل النزاع",
                "تم البت في النزاع. {detail}"});
        AR.put(NotificationType.CREATOR_VERIFIED, new String[]{"تم توثيق ملفك",
                "تم توثيق ملفك كمبدع: يمكنك الآن استقبال العروض. {detail}"});
        AR.put(NotificationType.CREATOR_REJECTED, new String[]{"لم يتم قبول ملفك",
                "لم يتم توثيق ملفك كمبدع. {detail}"});
        AR.put(NotificationType.REVIEW_RECEIVED, new String[]{"تقييم جديد", "لقد تلقيت تقييمًا. {detail}"});
        AR.put(NotificationType.UGC_OFFER, new String[]{"عرض حملة جديد",
                "تدعوك علامة تجارية للانضمام إلى حملة UGC. يرجى الرد قبل الموعد النهائي. {detail}"});
        AR.put(NotificationType.UGC_OFFER_ACCEPTED, new String[]{"تم قبول العرض",
                "قبل أحد المبدعين عرض حملتك. {detail}"});
        AR.put(NotificationType.UGC_OFFER_DECLINED, new String[]{"تم رفض العرض",
                "رفض أحد المبدعين عرض حملتك؛ يجري البحث عن بديل. {detail}"});
        AR.put(NotificationType.UGC_CAMPAIGN_ACTIVE, new String[]{"انطلقت الحملة",
                "تم تمويل الحملة وبدأت: اطّلع على الموجز وسلّم قبل الموعد النهائي. {detail}"});
        AR.put(NotificationType.UGC_CAMPAIGN_CANCELLED, new String[]{"تم إلغاء الحملة",
                "تم إلغاء الحملة. {detail}"});
        AR.put(NotificationType.UGC_PRODUCT_SHIPPED, new String[]{"تم شحن المنتج",
                "تم شحن منتجك. أكّد الاستلام فور وصوله: تبدأ مهلة التسليم من تلك اللحظة. {detail}"});
        AR.put(NotificationType.UGC_DELIVERABLE_SUBMITTED, new String[]{"محتوى بانتظار المراجعة",
                "أرسل أحد المبدعين محتوى: اعتمده أو اطلب تعديلًا. {detail}"});
        AR.put(NotificationType.UGC_DELIVERABLE_APPROVED, new String[]{"تم اعتماد المحتوى",
                "تم اعتماد محتواك. {detail}"});
        AR.put(NotificationType.UGC_REVISION_REQUESTED, new String[]{"طلب تعديل",
                "تطلب العلامة التجارية تعديل محتواك. {detail}"});
        AR.put(NotificationType.FILE_REJECTED, new String[]{"تم رفض الملف",
                "تم حجب أحد ملفاتك بواسطة الفحص ضد الفيروسات وحذفه. يرجى رفع نسخة سليمة. {detail}"});
        AR.put(NotificationType.SOCIAL_CONNECTION_EXPIRED, new String[]{"أعد ربط حسابك",
                "انتهت صلاحية الوصول إلى حسابك {detail}: أعد ربطه حتى تستمر إحصاءات منشوراتك في الجمع تلقائيًا."});
        AR.put(NotificationType.UGC_CREATOR_REMOVED, new String[]{"تمت إزالتك من الحملة",
                "تمت إزالتك من الحملة: أُعيدت حصتك المحتجزة إلى العلامة التجارية. {detail}"});
        AR.put(NotificationType.CONTENT_REMOVED, new String[]{"تمت إزالة محتوى",
                "أزال المشرف أحد محتوياتك. السبب: {detail}"});
        AR.put(NotificationType.REPORT_RESOLVED, new String[]{"تمت معالجة البلاغ",
                "راجع المشرف بلاغك. شكرًا على مساعدتك. {detail}"});
        AR.put(NotificationType.JOB_APPLICATION_RECEIVED, new String[]{"طلب ترشّح جديد",
                "تقدّم أحد المبدعين إلى مهمتك. قارن بين الطلبات واختر الأنسب. {detail}"});
        AR.put(NotificationType.JOB_APPLICATION_ACCEPTED, new String[]{"تم قبول ترشّحك",
                "تم قبول ترشّحك: ستدفع العلامة التجارية الحجز ثم يمكنك البدء. {detail}"});
        AR.put(NotificationType.JOB_APPLICATION_REJECTED, new String[]{"لم يتم اختيار ترشّحك",
                "لم يتم اختيار ترشّحك لهذه المهمة. {detail}"});
        AR.put(NotificationType.AGENCY_INVITATION, new String[]{"دعوة للانضمام إلى وكالة",
                "يدعوك مبدع للانضمام إلى وكالته. اقبل أو ارفض من التطبيق. {detail}"});
        AR.put(NotificationType.MILESTONE_SUBMITTED, new String[]{"تم تسليم مرحلة",
                "تم تسليم المرحلة «{detail}»: وافق عليها أو اطلب تعديلات من لوحة المشروع."});
        AR.put(NotificationType.MILESTONE_APPROVED, new String[]{"تمت الموافقة على مرحلة",
                "وافقت العلامة التجارية على المرحلة «{detail}»."});
        AR.put(NotificationType.MILESTONE_CHANGES_REQUESTED, new String[]{"طُلبت تعديلات",
                "طلبت العلامة التجارية تعديلات على المرحلة «{detail}»: اقرأ رسالتها في نقاش المرحلة."});
        AR.put(NotificationType.TASK_ASSIGNED, new String[]{"مهمة جديدة",
                "تم إسناد مهمة إليك: «{detail}»."});
        AR.put(NotificationType.PROJECT_REMINDER, new String[]{"موعد نهائي قريب",
                "حان موعد «{detail}» (غدًا أو تجاوز الموعد)."});
        AR.put(NotificationType.PROJECT_FILE_UPLOADED, new String[]{"ملف جديد في المشروع",
                "تمت إضافة ملف أو تحديثه في المشروع: «{detail}»."});
        AR.put(NotificationType.FILE_COMMENT, new String[]{"تعليق جديد على ملف",
                "علّق أحدهم على «{detail}»: افتح الملف لقراءة التعليق."});
        AR.put(NotificationType.CONTRACT_PROPOSED, new String[]{"عقد بانتظار توقيعك",
                "تقترح عليك العلامة التجارية عقد ترخيص حقوق: «{detail}». اقرأه ثم وقّعه أو ارفضه."});
        AR.put(NotificationType.CONTRACT_SIGNED, new String[]{"تم توقيع العقد",
                "تم توقيع العقد «{detail}» من الطرفين."});
        AR.put(NotificationType.CONTRACT_DECLINED, new String[]{"تم رفض العقد",
                "رفض المبدع العقد «{detail}»: اقرأ السبب واقترح نسخة جديدة."});
        AR.put(NotificationType.MEETING_INVITED, new String[]{"دعوة إلى اجتماع",
                "أنت مدعو إلى الاجتماع «{detail}». أجب من التطبيق."});
        AR.put(NotificationType.MEETING_UPDATED, new String[]{"تم تعديل الاجتماع",
                "تغيّر الاجتماع «{detail}» (الموعد أو التفاصيل): أكّد حضورك."});
        AR.put(NotificationType.MEETING_CANCELLED, new String[]{"تم إلغاء الاجتماع",
                "تم إلغاء الاجتماع «{detail}»."});
        AR.put(NotificationType.MEETING_REMINDER, new String[]{"اجتماع بعد ساعة",
                "يبدأ «{detail}» خلال أقل من ساعة: رابط الفيديو بانتظارك في التطبيق."});
        AR.put(NotificationType.WITHDRAWAL_PAID, new String[]{"تم تنفيذ السحب",
                "تم تحويل مبلغ سحبك {detail} إلى حسابك البنكي. احسب مدة معالجة مصرفك."});
        AR.put(NotificationType.WITHDRAWAL_REJECTED, new String[]{"تم رفض السحب",
                "تعذّرت معالجة طلب السحب: {detail}. عاد المبلغ إلى رصيدك."});
        AR.put(NotificationType.GRATUITY_RECEIVED, new String[]{"وصلتك بقشيش",
                "تشكرك علامة تجارية: {detail}. تم دفع المبلغ إليك."});
        AR.put(NotificationType.RETAINER_PROPOSED, new String[]{"اقتراح التزام شهري",
                "تقترح عليك علامة تجارية التزامًا شهريًا: «{detail}». اقبل أو ارفض من التطبيق."});
        AR.put(NotificationType.RETAINER_ACCEPTED, new String[]{"تم قبول الالتزام",
                "قبل المبدع الالتزام «{detail}»: يُنشأ كل شهر حجز يجب دفعه."});
        AR.put(NotificationType.RETAINER_DECLINED, new String[]{"تم رفض الالتزام",
                "رفض المبدع الالتزام «{detail}»."});
        AR.put(NotificationType.RETAINER_ENDED, new String[]{"انتهى الالتزام",
                "انتهى الالتزام «{detail}»: لن تُنشأ حجوزات أخرى."});
        AR.put(NotificationType.RETAINER_CYCLE_DUE, new String[]{"قسط شهري للدفع",
                "تم إنشاء حجز هذا الشهر لـ «{detail}»: ادفعه ليبدأ المبدع."});
        AR.put(NotificationType.SUBSCRIPTION_ACTIVATED, new String[]{"تم تفعيل الاشتراك",
                "باقتك «{detail}» مفعّلة: تُطبَّق عمولتها على مدفوعاتك القادمة."});
        AR.put(NotificationType.SUBSCRIPTION_EXPIRING, new String[]{"اشتراكك على وشك الانتهاء",
                "باقتك «{detail}» ستنتهي قريبًا. جدّدها للحفاظ على عمولتها."});
        AR.put(NotificationType.SUBSCRIPTION_EXPIRED, new String[]{"انتهى الاشتراك",
                "انتهت باقتك «{detail}»: تعود العمولة العادية للتطبيق."});
        AR.put(NotificationType.SUPPORT_REPLY, new String[]{"ردّ من الدعم",
                "ردّ الفريق على طلبك «{detail}»."});
        AR.put(NotificationType.REFERRAL_REWARDED, new String[]{"تمت مكافأة الإحالة",
                "تُطبَّق عمولة مخفّضة على دفعاتك القادمة. راجع «العروض والإحالة»."});
        AR.put(NotificationType.QUOTE_EXPIRED, new String[]{"انتهت صلاحية العرض",
                "انتهت صلاحية العرض الخاص بـ «{detail}». يمكن للمبدع تقديم عرض جديد."});
        AR.put(NotificationType.WITHDRAWAL_REQUESTED, new String[]{"طلب سحب بانتظار المعالجة",
                "طلب أحد المبدعين سحبًا. راجع قائمة «السحوبات». {detail}"});
        AR.put(NotificationType.GIG_ORDER_RECEIVED, new String[]{"طلب جديد",
                "طلبت علامة تجارية خدمتك. يلي ذلك الدفع ثم يبدأ الإنتاج. {detail}"});
        AR.put(NotificationType.QUOTE_REQUESTED, new String[]{"طلب عرض سعر",
                "تطلب منك علامة تجارية عرض سعر. اقرأ الطلب وناقشه ثم قدّم عرضك. {detail}"});
        AR.put(NotificationType.QUOTE_OFFERED, new String[]{"وصلك عرض",
                "سعّر أحد المبدعين طلب عرض السعر الخاص بك. اقبل العرض أو تابع النقاش. {detail}"});
        AR.put(NotificationType.QUOTE_ACCEPTED, new String[]{"تم قبول العرض",
                "تم قبول عرضك: ستدفع العلامة التجارية الحجز ثم يمكنك البدء. {detail}"});
        AR.put(NotificationType.QUOTE_DECLINED, new String[]{"أُغلق عرض السعر",
                "تم رفض عرض السعر أو سحبه. {detail}"});
    }

    private NotificationTemplates() {
    }

    /** @param locale « fr », « en » ou « ar » (toute autre valeur : français) */
    public static Rendered render(NotificationType type, String locale, String detail) {
        Text t = TEXTS.get(type);
        String d = detail == null ? "" : detail;
        String lang = SupportedLocales.of(locale);
        String[] ar = SupportedLocales.AR.equals(lang) ? AR.get(type) : null;
        String title;
        String body;
        if (ar != null) {
            title = ar[0];
            body = ar[1];
        } else if (SupportedLocales.EN.equals(lang)) {
            title = t.titleEn();
            body = t.bodyEn();
        } else {
            title = t.titleFr();
            body = t.bodyFr();
        }
        return new Rendered(title.replace("{detail}", d).trim(), body.replace("{detail}", d).trim());
    }

    /** Tous les types doivent avoir un modèle dans les deux langues d'origine. */
    public static boolean covers(NotificationType type) {
        return TEXTS.containsKey(type);
    }

    /** Vrai si le type a aussi un texte arabe. */
    public static boolean coversArabic(NotificationType type) {
        return AR.containsKey(type);
    }
}

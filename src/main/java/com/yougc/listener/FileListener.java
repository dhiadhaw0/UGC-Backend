package com.yougc.listener;

import com.yougc.enums.FilePurpose;
import com.yougc.enums.NotificationType;
import com.yougc.event.FileEvents.FileCleanedEvent;
import com.yougc.event.FileEvents.FileInfectedEvent;
import com.yougc.service.ChatService;
import com.yougc.service.NotificationService;
import com.yougc.service.PortfolioService;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Réaction à un fichier infecté : le propriétaire est prévenu et un élément de portfolio infecté disparaît du profil. */
@Component
public class FileListener {

    private final NotificationService notifications;
    private final PortfolioService portfolio;
    private final ChatService chat;

    public FileListener(NotificationService notifications, PortfolioService portfolio, ChatService chat) {
        this.notifications = notifications;
        this.portfolio = portfolio;
        this.chat = chat;
    }

    @EventListener
    public void onCleaned(FileCleanedEvent e) {
        if (e.purpose() == FilePurpose.CHAT) {
            chat.refreshAttachment(e.storageKey()); // les abonnés reçoivent le lien de téléchargement
        }
    }

    @EventListener
    public void onInfected(FileInfectedEvent e) {
        if (e.purpose() == FilePurpose.PORTFOLIO) {
            portfolio.removeInfected(e.storageKey());
        }
        if (e.purpose() == FilePurpose.CHAT) {
            chat.refreshAttachment(e.storageKey());
        }
        notifications.notify(e.ownerId(), NotificationType.FILE_REJECTED, "", Map.of("fileId", e.fileId().toString()));
    }
}

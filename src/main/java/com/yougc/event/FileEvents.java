package com.yougc.event;

import com.yougc.enums.FilePurpose;

import java.util.UUID;

/** Événements du cycle de vie des fichiers. */
public final class FileEvents {

    private FileEvents() {
    }

    /** L'analyse antivirus a conclu que le fichier est sain : il devient téléchargeable. */
    public record FileCleanedEvent(UUID fileId, UUID ownerId, String storageKey, FilePurpose purpose) {
    }

    /** L'analyse antivirus a détecté un virus : l'objet est supprimé du stockage. */
    public record FileInfectedEvent(UUID fileId, UUID ownerId, String storageKey, FilePurpose purpose, String signature) {
    }
}

package com.yougc.enums;

/** Résultat de l'analyse antivirus d'un fichier (table {@code files}). Seul CLEAN autorise le téléchargement et la validation. */
public enum FileScanStatus {
    PENDING, CLEAN, INFECTED, ERROR
}

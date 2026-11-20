package com.yougc.controller;

import com.yougc.dto.FileDtos.FileView;
import com.yougc.dto.PageResponse;
import com.yougc.enums.FileScanStatus;
import com.yougc.security.CurrentUser;
import com.yougc.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Suivi des analyses antivirus (back-office). */
@RestController
@RequestMapping("/api/v1/admin/files")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminFileController {

    private final FileService files;

    public AdminFileController(FileService files) {
        this.files = files;
    }

    @GetMapping
    @Operation(summary = "Fichiers et statut d'analyse antivirus (filtre par statut : PENDING, CLEAN, INFECTED, ERROR)")
    public PageResponse<FileView> list(@RequestParam(required = false) FileScanStatus status, @ParameterObject Pageable pageable) {
        return files.list(status, pageable);
    }

    @PostMapping("/{id}/rescan")
    @Operation(summary = "Relance l'analyse d'un fichier dont l'analyse a échoué (ERROR → PENDING)")
    public FileView rescan(@PathVariable UUID id) {
        return files.rescan(CurrentUser.id(), id);
    }
}

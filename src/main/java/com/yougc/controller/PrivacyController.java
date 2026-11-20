package com.yougc.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yougc.security.CurrentUser;
import com.yougc.service.AccountErasureService;
import com.yougc.service.DataExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Droits RGPD de l'utilisateur connecté : accès (export de ses données) et effacement (anonymisation). */
@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "privacy")
public class PrivacyController {

    /** POST /me/erasure : le mot de passe est redemandé (un jeton volé ne suffit pas à détruire un compte). */
    public record ErasureRequest(@NotBlank @Size(max = 200) String password) {
    }

    private final DataExportService exports;
    private final AccountErasureService erasure;

    public PrivacyController(DataExportService exports, AccountErasureService erasure) {
        this.exports = exports;
        this.erasure = erasure;
    }

    @GetMapping("/export")
    @Operation(summary = "Droit d'accès : toutes mes données personnelles en JSON (profil, scores, messages, adresses, historique...)")
    public ResponseEntity<JsonNode> export() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("yougc-my-data.json").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(exports.export(CurrentUser.actor()));
    }

    @PostMapping("/erasure")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Droit à l'effacement : anonymise mon compte (refusé tant qu'un engagement est en cours) ; mot de passe requis")
    public void erase(@Valid @RequestBody ErasureRequest request) {
        erasure.erase(CurrentUser.actor(), request.password());
    }
}

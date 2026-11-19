package com.yougc.controller;

import com.yougc.dto.UpdateMeRequest;

import com.yougc.security.CurrentUser;
import com.yougc.service.UserService;
import com.yougc.dto.UserView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "me")
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping
    @Operation(summary = "Compte de l'utilisateur connecté")
    public UserView me() {
        return users.getById(CurrentUser.id());
    }

    @PutMapping
    @Operation(summary = "Met à jour les informations du compte (nom, téléphone, avatar)")
    public UserView update(@Valid @RequestBody UpdateMeRequest request) {
        return users.updateProfile(CurrentUser.id(), request.firstName(), request.lastName(),
                request.phone(), request.avatarUrl());
    }
}

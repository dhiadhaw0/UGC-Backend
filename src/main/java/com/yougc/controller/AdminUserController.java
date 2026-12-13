package com.yougc.controller;

import com.yougc.dto.AdminUserDtos.AdminSelfView;
import com.yougc.dto.AdminUserDtos.AdminUserDetail;
import com.yougc.dto.AdminUserDtos.AdminUserRow;
import com.yougc.dto.AdminUserDtos.ChangeAdminRoleRequest;
import com.yougc.dto.AdminUserDtos.CreateAdministratorRequest;
import com.yougc.dto.AdminUserDtos.ReactivateUserRequest;
import com.yougc.dto.AdminUserDtos.SuspendUserRequest;
import com.yougc.dto.PageResponse;
import com.yougc.enums.AccountStatus;
import com.yougc.enums.UserType;
import com.yougc.security.CurrentUser;
import com.yougc.service.AdminUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Comptes et rôles d'administration. Les droits par rôle sont posés par {@code AdminScopeFilter} (matrice {@code AdminScopes}). */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "admin")
public class AdminUserController {

    private final AdminUserService service;

    public AdminUserController(AdminUserService service) {
        this.service = service;
    }

    @GetMapping("/me")
    @Operation(summary = "Mon rôle d'administration et les rubriques du back-office qu'il ouvre")
    public AdminSelfView adminSelf() {
        return service.self(CurrentUser.id());
    }

    @GetMapping("/users")
    @Operation(summary = "Recherche de comptes (texte libre sur e-mail, nom, société ; filtres type et état)")
    public PageResponse<AdminUserRow> searchUsers(@RequestParam(required = false) String q,
                                                  @RequestParam(required = false) UserType type,
                                                  @RequestParam(required = false) AccountStatus status,
                                                  @ParameterObject Pageable pageable) {
        return service.search(q, type, status, pageable);
    }

    @GetMapping("/users/{id}")
    @Operation(summary = "Détail d'un compte et historique de ses changements d'état")
    public AdminUserDetail userDetail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PostMapping("/users/{id}/suspend")
    @Operation(summary = "Suspend un compte (motif obligatoire) : l'accès est coupé tout de suite")
    public AdminUserDetail suspendUser(@PathVariable UUID id, @Valid @RequestBody SuspendUserRequest request) {
        return service.suspend(CurrentUser.id(), id, request.reason());
    }

    @PostMapping("/users/{id}/reactivate")
    @Operation(summary = "Réactive un compte suspendu")
    public AdminUserDetail reactivateUser(@PathVariable UUID id, @Valid @RequestBody(required = false) ReactivateUserRequest request) {
        return service.reactivate(CurrentUser.id(), id, request == null ? null : request.reason());
    }

    @PutMapping("/users/{id}/admin-role")
    @Operation(summary = "Change le rôle d'un administrateur (SUPER seulement ; jamais le sien)")
    public AdminUserDetail changeAdminRole(@PathVariable UUID id, @Valid @RequestBody ChangeAdminRoleRequest request) {
        return service.changeAdminRole(CurrentUser.id(), id, request.role());
    }

    @PostMapping("/admins")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un compte administrateur avec son rôle (SUPER seulement)")
    public AdminUserDetail createAdministrator(@Valid @RequestBody CreateAdministratorRequest request) {
        return service.createAdministrator(CurrentUser.id(), request);
    }
}

package com.smartlogistics.identity.presentation.rest;

import com.smartlogistics.identity.application.service.UserService;
import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.identity.domain.repository.PageQuery;
import com.smartlogistics.identity.presentation.request.CreateUserRequest;
import com.smartlogistics.identity.presentation.request.ResetPasswordRequest;
import com.smartlogistics.identity.presentation.request.UpdateRolesRequest;
import com.smartlogistics.identity.presentation.response.PageResponse;
import com.smartlogistics.identity.presentation.response.RoleResponse;
import com.smartlogistics.identity.presentation.response.UserResponse;
import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Kullanici ve rol yonetimi: yalnizca user:manage izni (ADMIN). */
@RestController
@RequestMapping("/api/v1")
@RequiresPermission(Permissions.USER_MANAGE)
@Tag(name = "Users")
public class UserController {

    private final UserService users;
    private final Clock clock;

    public UserController(UserService users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    private UserResponse view(User user) {
        return UserResponse.from(user, Instant.now(clock));
    }

    @GetMapping("/users")
    @Operation(summary = "Kullanici listesi (aktiflik ve rol filtreli, sayfali)")
    public PageResponse<UserResponse> list(@RequestParam(required = false) Boolean active,
                                           @RequestParam(required = false) String role,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size,
                                           @RequestParam(defaultValue = "createdAt,desc") String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        return PageResponse.from(users.search(active, role, new PageQuery(page, size, parts[0].trim(), desc))
                .map(this::view));
    }

    @GetMapping("/users/{id}")
    @Operation(summary = "Kullanici detayi")
    public UserResponse get(@PathVariable UUID id) {
        return view(users.get(id));
    }

    @PostMapping("/users")
    @Operation(summary = "Kullanici olustur",
            description = "STORE_OPERATOR tek rol olmali ve storeId gerektirir. Parola politikasi: >=12 karakter, harf+rakam, <=72 bayt.")
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        User created = users.create(request.email(), request.displayName(), request.password(), request.roles(),
                request.storeId());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(view(created));
    }

    @PutMapping("/users/{id}/roles")
    @Operation(summary = "Rolleri degistir (tum refresh token'lar iptal edilir; son yonetici ADMIN rolunu kaybedemez)")
    public UserResponse updateRoles(@PathVariable UUID id, @Valid @RequestBody UpdateRolesRequest request) {
        return view(users.updateRoles(id, request.roles(), request.storeId()));
    }

    @PostMapping("/users/{id}/deactivate")
    @Operation(summary = "Kullaniciyi pasiflestir (oturumlari kapanir; kendini veya son yoneticiyi pasiflestiremezsin)")
    public UserResponse deactivate(@PathVariable UUID id) {
        return view(users.deactivate(id, UUID.fromString(CurrentUser.require().userId())));
    }

    @PostMapping("/users/{id}/activate")
    @Operation(summary = "Kullaniciyi aktiflestir ve kilidini ac")
    public UserResponse activate(@PathVariable UUID id) {
        return view(users.activate(id));
    }

    @PostMapping("/users/{id}/password")
    @Operation(summary = "Yonetici parola sifirlama (hesap acilir, tum oturumlar kapanir)")
    public ResponseEntity<Void> resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request) {
        users.resetPassword(id, request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/roles")
    @Operation(summary = "Roller ve izinleri (rol/izin katalogu sabittir)")
    public List<RoleResponse> roles() {
        return users.listRoles().stream().map(RoleResponse::from).toList();
    }
}

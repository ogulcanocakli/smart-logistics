package com.smartlogistics.identity.presentation.rest;

import com.smartlogistics.identity.application.service.AuthService;
import com.smartlogistics.identity.application.service.LoginResult;
import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.identity.presentation.request.ChangePasswordRequest;
import com.smartlogistics.identity.presentation.request.LoginRequest;
import com.smartlogistics.identity.presentation.request.RefreshRequest;
import com.smartlogistics.identity.presentation.response.TokenResponse;
import com.smartlogistics.identity.presentation.response.UserResponse;
import com.smartlogistics.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService auth;
    private final Clock clock;

    public AuthController(AuthService auth, Clock clock) {
        this.auth = auth;
        this.clock = clock;
    }

    @PostMapping("/login")
    @PreAuthorize("permitAll()")
    @Operation(summary = "Giris: access token (15 dk) + refresh token (7 gun)",
            description = "Basarisizlik nedeni (yok/pasif/kilitli/yanlis parola) ayirt edilemez: hep 401. Ardisik 5 hatada hesap 15 dk kilitlenir.")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        LoginResult result = auth.login(request.email(), request.password());
        return TokenResponse.from(result, Instant.now(clock));
    }

    @PostMapping("/refresh")
    @PreAuthorize("permitAll()")
    @Operation(summary = "Refresh token'i dondur: yeni access + yeni refresh token",
            description = "Eski refresh token iptal edilir. Iptal edilmis bir token tekrar sunulursa (calinma suphesi) tum oturum ailesi iptal edilir.")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return TokenResponse.from(auth.refresh(request.refreshToken()), Instant.now(clock));
    }

    @PostMapping("/logout")
    @PreAuthorize("permitAll()")
    @Operation(summary = "Cikis: refresh token ailesini iptal et (idempotent)")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        auth.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Oturum acan kullanicinin profili")
    public UserResponse me() {
        User user = auth.me(UUID.fromString(CurrentUser.require().userId()));
        return UserResponse.from(user, Instant.now(clock));
    }

    @PostMapping("/password")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Kendi parolani degistir (tum refresh token'lar iptal edilir, yeniden giris gerekir)")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        auth.changePassword(UUID.fromString(CurrentUser.require().userId()), request.currentPassword(),
                request.newPassword());
        return ResponseEntity.noContent().build();
    }
}

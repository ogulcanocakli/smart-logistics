package com.smartlogistics.identity.application.service;

import com.smartlogistics.identity.application.port.AccessTokenIssuer;
import com.smartlogistics.identity.domain.exception.InvalidCredentialsException;
import com.smartlogistics.identity.domain.exception.InvalidRefreshTokenException;
import com.smartlogistics.identity.domain.exception.UserNotFoundException;
import com.smartlogistics.identity.domain.model.RefreshToken;
import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.identity.domain.repository.RefreshTokenRepository;
import com.smartlogistics.identity.domain.repository.RoleRepository;
import com.smartlogistics.identity.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Kimlik dogrulama: login (kilitlenme + zamanlama esitleme), refresh token ROTASYONU ve YENIDEN KULLANIM TESPITI,
 * logout, parola degistirme. (ADR-010)
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final String INVALID_CREDENTIALS = "Invalid email or password";
    static final String INVALID_REFRESH = "Invalid or expired refresh token";

    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository tokens;
    private final AccessTokenIssuer issuer;
    private final PasswordEncoder encoder;
    private final IdentityProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    /** Bilinmeyen/pasif hesaplarda da bir hash karsilastirmasi yapilir: yanit suresi hesabin varligini sizdirmaz. */
    private final String dummyHash;

    public AuthService(UserRepository users, RoleRepository roles, RefreshTokenRepository tokens,
                       AccessTokenIssuer issuer, PasswordEncoder encoder, IdentityProperties properties,
                       PlatformTransactionManager txManager, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.tokens = tokens;
        this.issuer = issuer;
        this.encoder = encoder;
        this.properties = properties;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.dummyHash = encoder.encode("timing-equalisation-only-" + UUID.randomUUID());
    }

    // ------------------------------------------------------------------ login

    /**
     * E-posta + parola ile giris. Basarisizligin nedeni (yok / pasif / kilitli / yanlis parola) istemciye
     * AYIRT EDILEMEZ bicimde bildirilir (kullanici numaralandirma yok).
     */
    public LoginResult login(String rawEmail, String password) {
        Instant now = Instant.now(clock);
        User user = users.findByEmail(normalize(rawEmail)).orElse(null);
        if (user == null) {
            encoder.matches(password, dummyHash);
            log.info("Login rejected: unknown account");
            throw new InvalidCredentialsException(INVALID_CREDENTIALS);
        }
        if (!user.active()) {
            encoder.matches(password, dummyHash);
            log.info("Login rejected: inactive account userId={}", user.id());
            throw new InvalidCredentialsException(INVALID_CREDENTIALS);
        }
        if (user.isLocked(now)) {
            // Kilitliyken DOGRU parola bile reddedilir; aksi halde kilit kaba kuvveti durdurmaz.
            encoder.matches(password, dummyHash);
            log.warn("Login rejected: account locked userId={}", user.id());
            throw new InvalidCredentialsException(INVALID_CREDENTIALS);
        }
        if (!encoder.matches(password, user.passwordHash())) {
            int attempts = users.registerFailedLogin(user.id(), properties.lockout().maxFailedAttempts(),
                    now.plus(properties.lockout().duration()), now);
            log.warn("Login failed: wrong password userId={} consecutiveFailures={}", user.id(), attempts);
            throw new InvalidCredentialsException(INVALID_CREDENTIALS);
        }
        users.registerSuccessfulLogin(user.id(), now);
        log.info("Login succeeded userId={}", user.id());
        return issue(user, UUID.randomUUID(), now);
    }

    // ------------------------------------------------------------------ refresh (rotasyon + yeniden kullanim tespiti)

    /**
     * Refresh token'i dondurur: eskisi iptal edilir, ayni ailede yenisi uretilir; access token guncel rol/izinlerle
     * yeniden imzalanir. Daha once iptal edilmis bir token tekrar sunulursa (calinmis olabilir) AILENIN TUMU iptal edilir.
     */
    public LoginResult refresh(String rawRefreshToken) {
        Instant now = Instant.now(clock);
        RefreshToken current = tokens.findByHash(hash(rawRefreshToken)).orElseThrow(
                () -> new InvalidRefreshTokenException(INVALID_REFRESH));
        if (current.isRevoked()) {
            reuseDetected(current, now);
            throw new InvalidRefreshTokenException(INVALID_REFRESH);
        }
        if (current.isExpired(now)) {
            throw new InvalidRefreshTokenException(INVALID_REFRESH);
        }
        User user = users.findById(current.userId()).orElse(null);
        if (user == null || !user.active()) {
            tokens.revokeFamily(current.familyId(), "USER_INACTIVE", now);
            throw new InvalidRefreshTokenException(INVALID_REFRESH);
        }
        LoginResult rotated = tx.execute(status -> {
            UUID newTokenId = UUID.randomUUID();
            // Atomik: eszamanli iki yenilemeden yalnizca biri eski token'i iptal edebilir.
            if (!tokens.revokeIfActive(current.id(), "ROTATED", newTokenId, now)) {
                return null;
            }
            return issue(user, current.familyId(), newTokenId, now);
        });
        if (rotated == null) {
            reuseDetected(current, now);
            throw new InvalidRefreshTokenException(INVALID_REFRESH);
        }
        return rotated;
    }

    private void reuseDetected(RefreshToken token, Instant now) {
        int revoked = tokens.revokeFamily(token.familyId(), "REUSE_DETECTED", now);
        log.warn("Refresh token reuse detected userId={} family={}; {} active token(s) revoked", token.userId(),
                token.familyId(), revoked);
    }

    /** Oturumu kapatir: refresh token ailesi iptal edilir. Bilinmeyen token icin de sessizce basarilidir. */
    public void logout(String rawRefreshToken) {
        tokens.findByHash(hash(rawRefreshToken)).ifPresent(token -> {
            tokens.revokeFamily(token.familyId(), "LOGOUT", Instant.now(clock));
            log.info("Logout userId={}", token.userId());
        });
    }

    // ------------------------------------------------------------------ hesap

    public User me(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    public Set<String> permissionsOf(User user) {
        return roles.permissionsOf(user.roles());
    }

    /**
     * Kendi parolasini degistirir. Yanlis mevcut parola, login ile ayni kilitlenme sayacina sayilir (calinmis bir
     * access token ile mevcut parolanin tahmin edilmesini engeller). Tum refresh token'lar iptal edilir.
     */
    public void changePassword(UUID userId, String currentPassword, String newPassword) {
        Instant now = Instant.now(clock);
        User user = users.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        if (user.isLocked(now) || !encoder.matches(currentPassword, user.passwordHash())) {
            users.registerFailedLogin(user.id(), properties.lockout().maxFailedAttempts(),
                    now.plus(properties.lockout().duration()), now);
            throw new IllegalArgumentException("Current password is incorrect");
        }
        PasswordPolicy.requireValid(newPassword, user.email());
        if (encoder.matches(newPassword, user.passwordHash())) {
            throw new IllegalArgumentException("The new password must differ from the current one");
        }
        tx.executeWithoutResult(status -> {
            users.setPasswordHash(userId, encoder.encode(newPassword), now);
            users.unlock(userId, now);
            tokens.revokeAllForUser(userId, "PASSWORD_CHANGED", now);
        });
        log.info("Password changed userId={}; all refresh tokens revoked", userId);
    }

    // ------------------------------------------------------------------ yardimcilar

    private LoginResult issue(User user, UUID familyId, Instant now) {
        return issue(user, familyId, UUID.randomUUID(), now);
    }

    private LoginResult issue(User user, UUID familyId, UUID tokenId, Instant now) {
        Set<String> permissions = roles.permissionsOf(user.roles());
        AccessTokenIssuer.IssuedToken access = issuer.issue(user, permissions, now);

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refreshValue = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant refreshExpires = now.plus(properties.jwt().refreshTokenTtl());
        tokens.insert(new RefreshToken(tokenId, user.id(), familyId, hash(refreshValue), now, refreshExpires, null,
                null, null));
        return new LoginResult(access.value(), access.expiresAt(), refreshValue, refreshExpires, user, permissions);
    }

    static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** SHA-256 ozeti (hex): refresh token'in kendisi asla saklanmaz. */
    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

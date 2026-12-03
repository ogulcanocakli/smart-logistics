package com.smartlogistics.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Gecerli istegin kimligi (SecurityContext'ten). Controller katmaninda actor ve magaza kapsami icin kullanilir. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Optional<AuthenticatedUser> get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof Jwt jwt) {
            return Optional.of(from(jwt));
        }
        return Optional.empty();
    }

    public static AuthenticatedUser require() {
        return get().orElseThrow(() -> new IllegalStateException("No authenticated user in the security context"));
    }

    /** Islemi yapan kimlik; kimliksiz (sistem) cagrilarda verilen yedek deger. */
    public static String actorOr(String fallback) {
        return get().map(AuthenticatedUser::actor).orElse(fallback);
    }

    /** Kullanici bir magazaya bagliysa o magazanin kimligi; aksi halde bos (tum veriye erisebilir). */
    public static Optional<UUID> storeScope() {
        return get().map(AuthenticatedUser::storeId);
    }

    /**
     * Satir bazli yetki: kapsamsiz kullanici (yonetici/depo vb.) her magazaya erisir; magazaya bagli kullanici yalnizca
     * kendi magazasina. Kaynagin magazasi bilinmiyorsa (null) kapsamli kullanici ERISEMEZ (en kisitli davranis).
     */
    public static boolean canAccessStore(UUID resourceStoreId) {
        Optional<UUID> scope = storeScope();
        return scope.isEmpty() || scope.get().equals(resourceStoreId);
    }

    public static AuthenticatedUser from(Jwt jwt) {
        return new AuthenticatedUser(jwt.getSubject(), jwt.getClaimAsString("email"),
                stringSet(jwt.getClaims().get("roles")), stringSet(jwt.getClaims().get("permissions")),
                uuid(jwt.getClaimAsString("storeId")));
    }

    private static Set<String> stringSet(Object claim) {
        Set<String> result = new HashSet<>();
        if (claim instanceof List<?> list) {
            list.forEach(o -> {
                if (o instanceof String s && !s.isBlank()) {
                    result.add(s);
                }
            });
        }
        return Set.copyOf(result);
    }

    private static UUID uuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            // Gecersiz kapsam talebi sessizce "kapsamsiz" sayilmamali: en kisitli davranis (hicbir magaza eslesmez).
            return new UUID(0, 0);
        }
    }
}

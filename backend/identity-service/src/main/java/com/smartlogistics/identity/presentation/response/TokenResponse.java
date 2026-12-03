package com.smartlogistics.identity.presentation.response;

import com.smartlogistics.identity.application.service.LoginResult;

import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public record TokenResponse(String tokenType, String accessToken, long expiresIn, String refreshToken,
                            Instant refreshTokenExpiresAt, Profile user) {

    public record Profile(UUID id, String email, String displayName, Set<String> roles, Set<String> permissions,
                          UUID storeId) {
    }

    public static TokenResponse from(LoginResult r, Instant now) {
        long expiresIn = Math.max(0, r.accessTokenExpiresAt().getEpochSecond() - now.getEpochSecond());
        return new TokenResponse("Bearer", r.accessToken(), expiresIn, r.refreshToken(), r.refreshTokenExpiresAt(),
                new Profile(r.user().id(), r.user().email(), r.user().displayName(), new TreeSet<>(r.user().roles()),
                        new TreeSet<>(r.permissions()), r.user().storeId()));
    }
}

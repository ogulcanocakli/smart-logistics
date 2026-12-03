package com.smartlogistics.identity.application.service;

import com.smartlogistics.identity.domain.model.User;

import java.time.Instant;
import java.util.Set;

/** Basarili login/refresh sonucu. refreshToken YALNIZCA bu yanitta acik metin olarak vardir (veritabaninda ozeti). */
public record LoginResult(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
                          Instant refreshTokenExpiresAt, User user, Set<String> permissions) {
}

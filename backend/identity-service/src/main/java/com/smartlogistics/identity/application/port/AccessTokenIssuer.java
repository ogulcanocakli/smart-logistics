package com.smartlogistics.identity.application.port;

import com.smartlogistics.identity.domain.model.User;

import java.time.Instant;
import java.util.Set;

/** Access token (JWT) uretir. Imza (ozel) anahtari yalnizca bu portun implementasyonunda bulunur. */
public interface AccessTokenIssuer {

    IssuedToken issue(User user, Set<String> permissions, Instant now);

    record IssuedToken(String value, Instant expiresAt) {
    }
}

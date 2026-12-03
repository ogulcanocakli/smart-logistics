package com.smartlogistics.identity.presentation.response;

import com.smartlogistics.identity.domain.model.User;

import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Kullanici gorunumu. Parola/ozeti ve kilitlenme sayaclari ASLA donmez. */
public record UserResponse(UUID id, String email, String displayName, boolean active, Set<String> roles, UUID storeId,
                           boolean locked, Instant lastLoginAt, Instant createdAt) {

    public static UserResponse from(User u, Instant now) {
        return new UserResponse(u.id(), u.email(), u.displayName(), u.active(), new TreeSet<>(u.roles()), u.storeId(),
                u.isLocked(now), u.lastLoginAt(), u.createdAt());
    }
}

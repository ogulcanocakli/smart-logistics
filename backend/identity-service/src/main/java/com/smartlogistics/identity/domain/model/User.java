package com.smartlogistics.identity.domain.model;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record User(UUID id, String email, String displayName, String passwordHash, boolean active, UUID storeId,
                   int failedLoginAttempts, Instant lockedUntil, Instant lastLoginAt, Set<String> roles,
                   Instant createdAt, Instant updatedAt, long version) {

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }
}

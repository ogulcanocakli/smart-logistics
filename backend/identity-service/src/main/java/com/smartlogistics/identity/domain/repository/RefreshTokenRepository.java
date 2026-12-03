package com.smartlogistics.identity.domain.repository;

import com.smartlogistics.identity.domain.model.RefreshToken;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository {

    void insert(RefreshToken token);

    Optional<RefreshToken> findByHash(String tokenHash);

    /**
     * Token'i ATOMIK olarak "rotasyonla iptal edildi" yapar. Yalnizca henuz iptal edilmemisse basarilidir; iki
     * esanli yenileme isteginden yalnizca biri true alir (digeri yeniden kullanim sayilir).
     */
    boolean revokeIfActive(UUID tokenId, String reason, UUID replacedBy, Instant now);

    /** Ailedeki iptal edilmemis tum token'lari iptal eder. */
    int revokeFamily(UUID familyId, String reason, Instant now);

    /** Kullanicinin iptal edilmemis tum token'larini iptal eder. */
    int revokeAllForUser(UUID userId, String reason, Instant now);

    void markReplaced(UUID tokenId, UUID replacedBy);
}

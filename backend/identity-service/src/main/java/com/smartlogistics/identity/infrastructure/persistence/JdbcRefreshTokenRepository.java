package com.smartlogistics.identity.infrastructure.persistence;

import com.smartlogistics.identity.domain.model.RefreshToken;
import com.smartlogistics.identity.domain.repository.RefreshTokenRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcRefreshTokenRepository implements RefreshTokenRepository {

    private static final String COLUMNS =
            "id, user_id, family_id, token_hash, issued_at, expires_at, revoked_at, revoked_reason, replaced_by";

    private static final RowMapper<RefreshToken> MAPPER = (rs, i) -> {
        OffsetDateTime revoked = rs.getObject("revoked_at", OffsetDateTime.class);
        return new RefreshToken(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                rs.getObject("family_id", UUID.class), rs.getString("token_hash"), JdbcSupport.instant(rs, "issued_at"),
                JdbcSupport.instant(rs, "expires_at"), revoked == null ? null : revoked.toInstant(),
                rs.getString("revoked_reason"), rs.getObject("replaced_by", UUID.class));
    };

    private final JdbcClient jdbc;

    JdbcRefreshTokenRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(RefreshToken t) {
        jdbc.sql("""
                        INSERT INTO refresh_tokens (id, user_id, family_id, token_hash, issued_at, expires_at)
                        VALUES (:id, :userId, :familyId, :hash, :issuedAt, :expiresAt)
                        """)
                .param("id", t.id()).param("userId", t.userId()).param("familyId", t.familyId())
                .param("hash", t.tokenHash()).param("issuedAt", JdbcSupport.ts(t.issuedAt()))
                .param("expiresAt", JdbcSupport.ts(t.expiresAt())).update();
    }

    @Override
    public Optional<RefreshToken> findByHash(String tokenHash) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM refresh_tokens WHERE token_hash = :hash").param("hash", tokenHash)
                .query(MAPPER).optional();
    }

    @Override
    public boolean revokeIfActive(UUID tokenId, String reason, UUID replacedBy, Instant now) {
        return jdbc.sql("""
                        UPDATE refresh_tokens SET revoked_at = :now, revoked_reason = :reason, replaced_by = :replacedBy
                         WHERE id = :id AND revoked_at IS NULL
                        """)
                .param("now", JdbcSupport.ts(now)).param("reason", reason).param("replacedBy", replacedBy, Types.OTHER)
                .param("id", tokenId).update() == 1;
    }

    @Override
    public int revokeFamily(UUID familyId, String reason, Instant now) {
        return jdbc.sql("UPDATE refresh_tokens SET revoked_at = :now, revoked_reason = :reason "
                        + "WHERE family_id = :family AND revoked_at IS NULL")
                .param("now", JdbcSupport.ts(now)).param("reason", reason).param("family", familyId).update();
    }

    @Override
    public int revokeAllForUser(UUID userId, String reason, Instant now) {
        return jdbc.sql("UPDATE refresh_tokens SET revoked_at = :now, revoked_reason = :reason "
                        + "WHERE user_id = :user AND revoked_at IS NULL")
                .param("now", JdbcSupport.ts(now)).param("reason", reason).param("user", userId).update();
    }

    @Override
    public void markReplaced(UUID tokenId, UUID replacedBy) {
        jdbc.sql("UPDATE refresh_tokens SET replaced_by = :replacedBy WHERE id = :id")
                .param("replacedBy", replacedBy).param("id", tokenId).update();
    }
}

package com.smartlogistics.identity.infrastructure.persistence;

import com.smartlogistics.identity.domain.model.User;
import com.smartlogistics.identity.domain.repository.PageQuery;
import com.smartlogistics.identity.domain.repository.PageResult;
import com.smartlogistics.identity.domain.repository.UserRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
class JdbcUserRepository implements UserRepository {

    private static final String COLUMNS = "u.id, u.email, u.display_name, u.password_hash, u.active, u.store_id, "
            + "u.failed_login_attempts, u.locked_until, u.last_login_at, u.created_at, u.updated_at, u.version";

    private static final Map<String, String> SORTABLE = Map.of("createdAt", "u.created_at", "email", "u.email",
            "displayName", "u.display_name");

    private final JdbcClient jdbc;

    JdbcUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Row(UUID id, String email, String displayName, String passwordHash, boolean active, UUID storeId,
                       int failedAttempts, Instant lockedUntil, Instant lastLoginAt, Instant createdAt,
                       Instant updatedAt, long version) {

        static Row map(ResultSet rs, int i) throws SQLException {
            OffsetDateTime locked = rs.getObject("locked_until", OffsetDateTime.class);
            OffsetDateTime last = rs.getObject("last_login_at", OffsetDateTime.class);
            return new Row(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("display_name"),
                    rs.getString("password_hash"), rs.getBoolean("active"), rs.getObject("store_id", UUID.class),
                    rs.getInt("failed_login_attempts"), locked == null ? null : locked.toInstant(),
                    last == null ? null : last.toInstant(), JdbcSupport.instant(rs, "created_at"),
                    JdbcSupport.instant(rs, "updated_at"), rs.getLong("version"));
        }

        User toUser(Set<String> roles) {
            return new User(id, email, displayName, passwordHash, active, storeId, failedAttempts, lockedUntil,
                    lastLoginAt, roles, createdAt, updatedAt, version);
        }
    }

    @Override
    public void insert(User u) {
        jdbc.sql("""
                        INSERT INTO users (id, email, display_name, password_hash, active, store_id,
                                           failed_login_attempts, created_at, updated_at, version)
                        VALUES (:id, :email, :displayName, :passwordHash, :active, :storeId, 0, :now, :now, 0)
                        """)
                .param("id", u.id()).param("email", u.email()).param("displayName", u.displayName())
                .param("passwordHash", u.passwordHash()).param("active", u.active())
                .param("storeId", u.storeId(), Types.OTHER).param("now", JdbcSupport.ts(u.createdAt())).update();
        insertRoles(u.id(), u.roles());
    }

    private void insertRoles(UUID userId, Set<String> roles) {
        for (String role : roles) {
            jdbc.sql("INSERT INTO user_roles (user_id, role_name) VALUES (:u, :r)").param("u", userId).param("r", role)
                    .update();
        }
    }

    @Override
    public Optional<User> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM users u WHERE u.id = :id").param("id", id).query(Row::map)
                .optional().map(r -> r.toUser(rolesOf(List.of(r.id())).getOrDefault(r.id(), Set.of())));
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM users u WHERE lower(u.email) = lower(:email)")
                .param("email", email).query(Row::map).optional()
                .map(r -> r.toUser(rolesOf(List.of(r.id())).getOrDefault(r.id(), Set.of())));
    }

    private Map<UUID, Set<String>> rolesOf(List<UUID> userIds) {
        Map<UUID, Set<String>> byUser = new HashMap<>();
        if (userIds.isEmpty()) {
            return byUser;
        }
        jdbc.sql("SELECT user_id, role_name FROM user_roles WHERE user_id IN (:ids)").param("ids", userIds)
                .query((rs, i) -> Map.entry(rs.getObject("user_id", UUID.class), rs.getString("role_name")))
                .list().forEach(e -> byUser.computeIfAbsent(e.getKey(), k -> new HashSet<>()).add(e.getValue()));
        return byUser;
    }

    @Override
    public long count() {
        return jdbc.sql("SELECT count(*) FROM users").query(Long.class).single();
    }

    @Override
    public PageResult<User> search(Boolean active, String role, PageQuery pq) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (active != null) {
            where.append(" AND u.active = :active");
            params.put("active", active);
        }
        if (role != null) {
            where.append(" AND EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id AND ur.role_name = :role)");
            params.put("role", role);
        }
        long total = jdbc.sql("SELECT count(*) FROM users u" + where).params(params).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM users u" + where + " ORDER BY "
                        + JdbcSupport.orderBy(pq, SORTABLE, "u.created_at", true).replace(", id", ", u.id")
                        + " LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(Row::map).list();
        Map<UUID, Set<String>> roles = rolesOf(rows.stream().map(Row::id).collect(Collectors.toList()));
        return JdbcSupport.page(rows.stream().map(r -> r.toUser(roles.getOrDefault(r.id(), Set.of()))).toList(), pq,
                total);
    }

    @Override
    public long countActiveAdmins() {
        return jdbc.sql("""
                        SELECT count(*) FROM users u
                         WHERE u.active AND EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id
                                                     AND ur.role_name = 'ADMIN')
                        """).query(Long.class).single();
    }

    @Override
    public void replaceRoles(UUID userId, Set<String> roles, UUID storeId, Instant now) {
        jdbc.sql("DELETE FROM user_roles WHERE user_id = :id").param("id", userId).update();
        insertRoles(userId, roles);
        jdbc.sql("UPDATE users SET store_id = :storeId, updated_at = :now, version = version + 1 WHERE id = :id")
                .param("storeId", storeId, Types.OTHER).param("now", JdbcSupport.ts(now)).param("id", userId).update();
    }

    @Override
    public void setActive(UUID userId, boolean active, Instant now) {
        jdbc.sql("UPDATE users SET active = :active, updated_at = :now, version = version + 1 WHERE id = :id")
                .param("active", active).param("now", JdbcSupport.ts(now)).param("id", userId).update();
    }

    @Override
    public void setPasswordHash(UUID userId, String passwordHash, Instant now) {
        jdbc.sql("UPDATE users SET password_hash = :hash, updated_at = :now, version = version + 1 WHERE id = :id")
                .param("hash", passwordHash).param("now", JdbcSupport.ts(now)).param("id", userId).update();
    }

    @Override
    public int registerFailedLogin(UUID userId, int maxAttempts, Instant lockedUntil, Instant now) {
        return jdbc.sql("""
                        UPDATE users
                           SET failed_login_attempts = failed_login_attempts + 1,
                               locked_until = CASE WHEN failed_login_attempts + 1 >= :max THEN :until ELSE locked_until END,
                               updated_at = :now
                         WHERE id = :id
                        RETURNING failed_login_attempts
                        """)
                .param("max", maxAttempts).param("until", JdbcSupport.ts(lockedUntil)).param("now", JdbcSupport.ts(now))
                .param("id", userId).query(Integer.class).single();
    }

    @Override
    public void registerSuccessfulLogin(UUID userId, Instant now) {
        jdbc.sql("""
                        UPDATE users SET failed_login_attempts = 0, locked_until = NULL, last_login_at = :now,
                                         updated_at = :now WHERE id = :id
                        """).param("now", JdbcSupport.ts(now)).param("id", userId).update();
    }

    @Override
    public void unlock(UUID userId, Instant now) {
        jdbc.sql("UPDATE users SET failed_login_attempts = 0, locked_until = NULL, updated_at = :now WHERE id = :id")
                .param("now", JdbcSupport.ts(now)).param("id", userId).update();
    }
}

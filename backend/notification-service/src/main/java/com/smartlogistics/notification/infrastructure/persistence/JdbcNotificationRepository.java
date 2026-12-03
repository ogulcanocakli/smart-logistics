package com.smartlogistics.notification.infrastructure.persistence;

import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Notification;
import com.smartlogistics.notification.domain.model.NotificationStatus;
import com.smartlogistics.notification.domain.repository.NotificationRepository;
import com.smartlogistics.notification.domain.repository.PageQuery;
import com.smartlogistics.notification.domain.repository.PageResult;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcNotificationRepository implements NotificationRepository {

    private static final String COLUMNS = "id, dedupe_key, event_type, source_event_id, correlation_id, channel, "
            + "recipient, subject, body, status, attempts, last_error, order_id, store_id, created_at, queued_at, "
            + "sent_at, read_at, updated_at";

    private final JdbcClient jdbc;

    JdbcNotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime ts(Instant i) {
        return i == null ? null : i.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Notification map(ResultSet rs, int row) throws SQLException {
        return new Notification(rs.getObject("id", UUID.class), rs.getString("dedupe_key"), rs.getString("event_type"),
                rs.getObject("source_event_id", UUID.class), rs.getString("correlation_id"),
                Channel.valueOf(rs.getString("channel")), rs.getString("recipient"), rs.getString("subject"),
                rs.getString("body"), NotificationStatus.valueOf(rs.getString("status")), rs.getInt("attempts"),
                rs.getString("last_error"), rs.getObject("order_id", UUID.class), rs.getObject("store_id", UUID.class),
                instant(rs, "created_at"), instant(rs, "queued_at"), instant(rs, "sent_at"), instant(rs, "read_at"),
                instant(rs, "updated_at"));
    }

    @Override
    public boolean insert(Notification n) {
        return jdbc.sql("""
                INSERT INTO notifications (id, dedupe_key, event_type, source_event_id, correlation_id, channel,
                    recipient, subject, body, status, attempts, last_error, order_id, store_id, created_at, queued_at,
                    sent_at, read_at, updated_at)
                VALUES (:id, :dedupe, :eventType, :sourceEvent, :correlation, :channel, :recipient, :subject, :body,
                    :status, :attempts, :lastError, :orderId, :storeId, :createdAt, :queuedAt, :sentAt, :readAt,
                    :updatedAt)
                ON CONFLICT (dedupe_key) DO NOTHING
                """)
                .param("id", n.id()).param("dedupe", n.dedupeKey(), Types.VARCHAR).param("eventType", n.eventType())
                .param("sourceEvent", n.sourceEventId(), Types.OTHER)
                .param("correlation", n.correlationId(), Types.VARCHAR).param("channel", n.channel().name())
                .param("recipient", n.recipient()).param("subject", n.subject()).param("body", n.body())
                .param("status", n.status().name()).param("attempts", n.attempts())
                .param("lastError", n.lastError(), Types.VARCHAR).param("orderId", n.orderId(), Types.OTHER)
                .param("storeId", n.storeId(), Types.OTHER).param("createdAt", ts(n.createdAt()))
                .param("queuedAt", ts(n.queuedAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("sentAt", ts(n.sentAt()), Types.TIMESTAMP_WITH_TIMEZONE)
                .param("readAt", ts(n.readAt()), Types.TIMESTAMP_WITH_TIMEZONE).param("updatedAt", ts(n.updatedAt()))
                .update() == 1;
    }

    @Override
    public Optional<Notification> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notifications WHERE id = :id").param("id", id)
                .query(JdbcNotificationRepository::map).optional();
    }

    @Override
    public PageResult<Notification> search(NotificationStatus status, String eventType, PageQuery pq) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (status != null) {
            where.append(" AND status = :status");
            params.put("status", status.name());
        }
        if (eventType != null && !eventType.isBlank()) {
            where.append(" AND event_type = :eventType");
            params.put("eventType", eventType);
        }
        return page(where.toString(), params, pq);
    }

    @Override
    public PageResult<Notification> inbox(String userId, boolean unreadOnly, PageQuery pq) {
        StringBuilder where = new StringBuilder(" WHERE channel = 'IN_APP' AND recipient = :user");
        if (unreadOnly) {
            where.append(" AND read_at IS NULL");
        }
        return page(where.toString(), new HashMap<>(Map.of("user", userId)), pq);
    }

    private PageResult<Notification> page(String where, Map<String, Object> params, PageQuery pq) {
        long total = jdbc.sql("SELECT count(*) FROM notifications" + where).params(params).query(Long.class).single();
        List<Notification> rows = jdbc.sql("SELECT " + COLUMNS + " FROM notifications" + where
                        + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .params(params).param("limit", pq.size()).param("offset", (long) pq.page() * pq.size())
                .query(JdbcNotificationRepository::map).list();
        int totalPages = (int) Math.ceil(total / (double) pq.size());
        return new PageResult<>(rows, pq.page(), pq.size(), total, totalPages);
    }

    @Override
    public List<Notification> lockPending(int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notifications WHERE status = 'PENDING' AND channel = 'EMAIL' "
                        + "ORDER BY created_at, id LIMIT :limit FOR UPDATE SKIP LOCKED")
                .param("limit", limit).query(JdbcNotificationRepository::map).list();
    }

    @Override
    public boolean markQueued(UUID id, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'QUEUED', queued_at = :now, updated_at = :now "
                        + "WHERE id = :id AND status = 'PENDING'")
                .param("id", id).param("now", ts(now)).update() == 1;
    }

    @Override
    public boolean markPending(UUID id, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'PENDING', queued_at = NULL, updated_at = :now "
                        + "WHERE id = :id AND status = 'QUEUED'")
                .param("id", id).param("now", ts(now)).update() == 1;
    }

    @Override
    public int requeueStale(Instant before, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'PENDING', updated_at = :now "
                        + "WHERE status = 'QUEUED' AND queued_at < :before")
                .param("before", ts(before)).param("now", ts(now)).update();
    }

    @Override
    public Optional<Notification> beginAttempt(UUID id, Instant now) {
        return jdbc.sql("UPDATE notifications SET attempts = attempts + 1, updated_at = :now "
                        + "WHERE id = :id AND status = 'QUEUED' RETURNING " + COLUMNS)
                .param("id", id).param("now", ts(now)).query(JdbcNotificationRepository::map).optional();
    }

    @Override
    public boolean markSent(UUID id, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'SENT', sent_at = :now, last_error = NULL, updated_at = :now "
                        + "WHERE id = :id AND status = 'QUEUED'")
                .param("id", id).param("now", ts(now)).update() == 1;
    }

    @Override
    public boolean markFailed(UUID id, String error, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'FAILED', last_error = :error, updated_at = :now "
                        + "WHERE id = :id AND status = 'QUEUED'")
                .param("id", id).param("error", error).param("now", ts(now)).update() == 1;
    }

    @Override
    public boolean requeueFailed(UUID id, Instant now) {
        return jdbc.sql("UPDATE notifications SET status = 'PENDING', attempts = 0, updated_at = :now "
                        + "WHERE id = :id AND status = 'FAILED'")
                .param("id", id).param("now", ts(now)).update() == 1;
    }

    @Override
    public boolean markRead(UUID id, String userId, Instant now) {
        return jdbc.sql("UPDATE notifications SET read_at = COALESCE(read_at, :now), updated_at = :now "
                        + "WHERE id = :id AND channel = 'IN_APP' AND recipient = :user")
                .param("id", id).param("user", userId).param("now", ts(now)).update() == 1;
    }
}

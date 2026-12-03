package com.smartlogistics.notification.infrastructure.persistence;

import com.smartlogistics.notification.domain.model.Channel;
import com.smartlogistics.notification.domain.model.Subscription;
import com.smartlogistics.notification.domain.repository.SubscriptionRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcSubscriptionRepository implements SubscriptionRepository {

    private static final String COLUMNS = "id, channel, target, event_type, store_id, created_by, created_at";

    private final JdbcClient jdbc;

    JdbcSubscriptionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Subscription map(ResultSet rs, int row) throws SQLException {
        return new Subscription(rs.getObject("id", UUID.class), Channel.valueOf(rs.getString("channel")),
                rs.getString("target"), rs.getString("event_type"), rs.getObject("store_id", UUID.class),
                rs.getString("created_by"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    @Override
    public void insert(Subscription s) {
        jdbc.sql("INSERT INTO notification_subscriptions (id, channel, target, event_type, store_id, created_by, "
                        + "created_at) VALUES (:id, :channel, :target, :eventType, :storeId, :by, :at)")
                .param("id", s.id()).param("channel", s.channel().name()).param("target", s.target())
                .param("eventType", s.eventType()).param("storeId", s.storeId(), Types.OTHER)
                .param("by", s.createdBy()).param("at", s.createdAt().atOffset(ZoneOffset.UTC)).update();
    }

    @Override
    public List<Subscription> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notification_subscriptions ORDER BY created_at, id")
                .query(JdbcSubscriptionRepository::map).list();
    }

    @Override
    public Optional<Subscription> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM notification_subscriptions WHERE id = :id").param("id", id)
                .query(JdbcSubscriptionRepository::map).optional();
    }

    @Override
    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM notification_subscriptions WHERE id = :id").param("id", id).update() == 1;
    }

    @Override
    public List<Subscription> findMatching(String eventType, UUID storeId) {
        String storeFilter = storeId == null ? "store_id IS NULL" : "(store_id IS NULL OR store_id = :storeId)";
        var spec = jdbc.sql("SELECT " + COLUMNS + " FROM notification_subscriptions WHERE event_type = :eventType AND "
                + storeFilter + " ORDER BY created_at, id").param("eventType", eventType);
        if (storeId != null) {
            spec = spec.param("storeId", storeId);
        }
        return spec.query(JdbcSubscriptionRepository::map).list();
    }
}

package com.smartlogistics.order.infrastructure.persistence;

import com.smartlogistics.order.domain.model.SagaInstance;
import com.smartlogistics.order.domain.model.SagaStatus;
import com.smartlogistics.order.domain.model.SagaStep;
import com.smartlogistics.order.domain.repository.SagaRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcSagaRepository implements SagaRepository {

    private static final String COLUMNS = "id, order_id, step, status, started_at, updated_at, deadline_at, version";

    private static final RowMapper<SagaInstance> MAPPER = (rs, i) -> {
        OffsetDateTime deadline = rs.getObject("deadline_at", OffsetDateTime.class);
        return SagaInstance.restore(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                SagaStep.valueOf(rs.getString("step")), SagaStatus.valueOf(rs.getString("status")),
                JdbcSupport.instant(rs, "started_at"), JdbcSupport.instant(rs, "updated_at"),
                deadline == null ? null : deadline.toInstant(), rs.getLong("version"));
    };

    private final JdbcClient jdbc;

    JdbcSagaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(SagaInstance s) {
        jdbc.sql("""
                        INSERT INTO saga_instances (id, order_id, saga_type, step, status, started_at, updated_at,
                                                    deadline_at, version)
                        VALUES (:id, :orderId, :type, :step, :status, :startedAt, :updatedAt, :deadlineAt, 0)
                        """)
                .param("id", s.getId()).param("orderId", s.getOrderId()).param("type", SagaInstance.TYPE)
                .param("step", s.getStep().name()).param("status", s.getStatus().name())
                .param("startedAt", JdbcSupport.ts(s.getStartedAt())).param("updatedAt", JdbcSupport.ts(s.getUpdatedAt()))
                .param("deadlineAt", s.getDeadlineAt() == null ? null : JdbcSupport.ts(s.getDeadlineAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .update();
        s.markPersisted(0);
    }

    @Override
    public void update(SagaInstance s) {
        int rows = jdbc.sql("""
                        UPDATE saga_instances SET step = :step, status = :status, updated_at = :updatedAt,
                                                  deadline_at = :deadlineAt, version = version + 1
                         WHERE id = :id AND version = :version
                        """)
                .param("step", s.getStep().name()).param("status", s.getStatus().name())
                .param("updatedAt", JdbcSupport.ts(s.getUpdatedAt()))
                .param("deadlineAt", s.getDeadlineAt() == null ? null : JdbcSupport.ts(s.getDeadlineAt()),
                        Types.TIMESTAMP_WITH_TIMEZONE)
                .param("id", s.getId()).param("version", s.getVersion()).update();
        if (rows == 0) {
            throw new OptimisticLockingFailureException("Saga of order " + s.getOrderId() + " was modified concurrently");
        }
        s.markPersisted(s.getVersion() + 1);
    }

    @Override
    public Optional<SagaInstance> findByOrderId(UUID orderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM saga_instances WHERE order_id = :id").param("id", orderId)
                .query(MAPPER).optional();
    }

    @Override
    public List<UUID> findOverdueOrderIds(SagaStatus status, Instant now, int limit) {
        return jdbc.sql("SELECT order_id FROM saga_instances WHERE status = :status AND deadline_at IS NOT NULL "
                        + "AND deadline_at < :now ORDER BY deadline_at LIMIT :limit")
                .param("status", status.name()).param("now", JdbcSupport.ts(now)).param("limit", limit)
                .query(UUID.class).list();
    }
}

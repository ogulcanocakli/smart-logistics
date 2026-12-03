package com.smartlogistics.inventory.infrastructure.persistence;

import com.smartlogistics.inventory.domain.repository.ReferenceDataRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

@Repository
class JdbcReferenceDataRepository implements ReferenceDataRepository {

    private final JdbcClient jdbc;

    JdbcReferenceDataRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void upsertProduct(UUID productId, String sku, String name, boolean active, Instant eventTime,
                              Instant now) {
        jdbc.sql("""
                        INSERT INTO product_refs (product_id, sku, name, active, last_event_at, updated_at)
                        VALUES (:id, :sku, :name, :active, :eventTime, :now)
                        ON CONFLICT (product_id) DO UPDATE
                           SET sku = EXCLUDED.sku,
                               name = COALESCE(EXCLUDED.name, product_refs.name),
                               active = EXCLUDED.active,
                               last_event_at = EXCLUDED.last_event_at,
                               updated_at = EXCLUDED.updated_at
                         WHERE product_refs.last_event_at <= EXCLUDED.last_event_at
                        """)
                .param("id", productId).param("sku", sku).param("name", name, Types.VARCHAR).param("active", active)
                .param("eventTime", JdbcSupport.ts(eventTime)).param("now", JdbcSupport.ts(now))
                .update();
    }

    @Override
    public void markProductInactive(UUID productId, String sku, Instant eventTime, Instant now) {
        upsertProduct(productId, sku, null, false, eventTime, now);
    }

    @Override
    public void upsertWarehouse(UUID warehouseId, String code, String name, String status, Instant eventTime,
                                Instant now) {
        jdbc.sql("""
                        INSERT INTO warehouse_refs (warehouse_id, code, name, status, last_event_at, updated_at)
                        VALUES (:id, :code, :name, :status, :eventTime, :now)
                        ON CONFLICT (warehouse_id) DO UPDATE
                           SET code = EXCLUDED.code,
                               name = COALESCE(EXCLUDED.name, warehouse_refs.name),
                               status = EXCLUDED.status,
                               last_event_at = EXCLUDED.last_event_at,
                               updated_at = EXCLUDED.updated_at
                         WHERE warehouse_refs.last_event_at <= EXCLUDED.last_event_at
                        """)
                .param("id", warehouseId).param("code", code).param("name", name, Types.VARCHAR)
                .param("status", status).param("eventTime", JdbcSupport.ts(eventTime))
                .param("now", JdbcSupport.ts(now))
                .update();
    }

    @Override
    public boolean productKnown(UUID productId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM product_refs WHERE product_id = :id)")
                .param("id", productId).query(Boolean.class).single();
    }

    @Override
    public boolean warehouseKnown(UUID warehouseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM warehouse_refs WHERE warehouse_id = :id)")
                .param("id", warehouseId).query(Boolean.class).single();
    }

    @Override
    public Boolean productActive(UUID productId) {
        return jdbc.sql("SELECT active FROM product_refs WHERE product_id = :id")
                .param("id", productId).query(Boolean.class).optional().orElse(null);
    }

    @Override
    public String warehouseStatus(UUID warehouseId) {
        return jdbc.sql("SELECT status FROM warehouse_refs WHERE warehouse_id = :id")
                .param("id", warehouseId).query(String.class).optional().orElse(null);
    }
}

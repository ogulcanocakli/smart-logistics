package com.smartlogistics.order.infrastructure.persistence;

import com.smartlogistics.order.domain.model.Store;
import com.smartlogistics.order.domain.repository.StoreRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcStoreRepository implements StoreRepository {

    private static final String COLUMNS = "id, code, name, city, active, created_at, updated_at, version";

    private static final RowMapper<Store> MAPPER = (rs, i) -> new Store(rs.getObject("id", UUID.class),
            rs.getString("code"), rs.getString("name"), rs.getString("city"), rs.getBoolean("active"),
            JdbcSupport.instant(rs, "created_at"), JdbcSupport.instant(rs, "updated_at"), rs.getLong("version"));

    private final JdbcClient jdbc;

    JdbcStoreRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Store s) {
        jdbc.sql("""
                        INSERT INTO stores (id, code, name, city, active, created_at, updated_at, version)
                        VALUES (:id, :code, :name, :city, :active, :createdAt, :updatedAt, 0)
                        """)
                .param("id", s.id()).param("code", s.code()).param("name", s.name()).param("city", s.city())
                .param("active", s.active()).param("createdAt", JdbcSupport.ts(s.createdAt()))
                .param("updatedAt", JdbcSupport.ts(s.updatedAt())).update();
    }

    @Override
    public Optional<Store> findById(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stores WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    @Override
    public boolean existsByCode(String code) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM stores WHERE code = :code)").param("code", code)
                .query(Boolean.class).single();
    }

    @Override
    public List<Store> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM stores ORDER BY code").query(MAPPER).list();
    }
}

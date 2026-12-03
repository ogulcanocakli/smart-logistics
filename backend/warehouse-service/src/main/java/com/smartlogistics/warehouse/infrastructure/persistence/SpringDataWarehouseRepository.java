package com.smartlogistics.warehouse.infrastructure.persistence;

import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

interface SpringDataWarehouseRepository extends JpaRepository<WarehouseEntity, UUID> {

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    @Query("""
            select w from WarehouseEntity w
            where (:status is null or w.status = :status)
              and (lower(w.name) like :pattern
                   or lower(w.code) like :pattern
                   or lower(w.city) like :pattern)
            """)
    /** pattern her zaman dolu (arama yoksa "%"); null parametre PostgreSQL'de tip cikarimini bozar. */
    Page<WarehouseEntity> search(@Param("pattern") String pattern, @Param("status") WarehouseStatus status, Pageable pageable);
}

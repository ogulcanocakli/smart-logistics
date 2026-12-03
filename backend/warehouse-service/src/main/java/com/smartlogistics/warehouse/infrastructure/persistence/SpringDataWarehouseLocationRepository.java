package com.smartlogistics.warehouse.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface SpringDataWarehouseLocationRepository extends JpaRepository<WarehouseLocationEntity, UUID> {

    List<WarehouseLocationEntity> findByWarehouseIdOrderByCodeAsc(UUID warehouseId);

    boolean existsByWarehouseIdAndCode(UUID warehouseId, String code);
}

package com.smartlogistics.warehouse.domain.repository;

import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;

import java.util.Optional;
import java.util.UUID;

public interface WarehouseRepository {

    Warehouse save(Warehouse warehouse);

    Optional<Warehouse> findById(UUID id);

    boolean existsByCode(String code);

    boolean existsByCodeAndIdNot(String code, UUID id);

    PageResult<Warehouse> search(String query, WarehouseStatus status, PageQuery pageQuery);
}

package com.smartlogistics.warehouse.domain.repository;

import com.smartlogistics.warehouse.domain.model.WarehouseLocation;

import java.util.List;
import java.util.UUID;

public interface WarehouseLocationRepository {

    WarehouseLocation save(WarehouseLocation location);

    List<WarehouseLocation> findByWarehouseId(UUID warehouseId);

    boolean existsByWarehouseIdAndCode(UUID warehouseId, String code);
}

package com.smartlogistics.warehouse.application.port;

import com.smartlogistics.warehouse.domain.model.Warehouse;

/** Depo domain event'lerini yayinlar; cagri, degisikligi yapan transaction icinde olmalidir (Transactional Outbox). */
public interface WarehouseEventPublisher {

    void warehouseCreated(Warehouse warehouse);

    void warehouseUpdated(Warehouse warehouse);
}

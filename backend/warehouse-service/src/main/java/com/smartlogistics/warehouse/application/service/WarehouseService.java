package com.smartlogistics.warehouse.application.service;

import com.smartlogistics.warehouse.application.command.LocationCommand;
import com.smartlogistics.warehouse.application.command.WarehouseCommand;
import com.smartlogistics.warehouse.application.port.WarehouseEventPublisher;
import com.smartlogistics.warehouse.domain.exception.DuplicateLocationCodeException;
import com.smartlogistics.warehouse.domain.exception.DuplicateWarehouseCodeException;
import com.smartlogistics.warehouse.domain.exception.WarehouseNotFoundException;
import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseLocation;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import com.smartlogistics.warehouse.domain.repository.PageQuery;
import com.smartlogistics.warehouse.domain.repository.PageResult;
import com.smartlogistics.warehouse.domain.repository.WarehouseLocationRepository;
import com.smartlogistics.warehouse.domain.repository.WarehouseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class WarehouseService {

    private static final Logger log = LoggerFactory.getLogger(WarehouseService.class);

    private final WarehouseRepository warehouses;
    private final WarehouseLocationRepository locations;
    private final WarehouseEventPublisher events;
    private final Clock clock;

    public WarehouseService(WarehouseRepository warehouses, WarehouseLocationRepository locations,
                            WarehouseEventPublisher events, Clock clock) {
        this.warehouses = warehouses;
        this.locations = locations;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Warehouse create(WarehouseCommand cmd) {
        Warehouse warehouse = Warehouse.create(cmd.code(), cmd.name(), cmd.addressLine(), cmd.city(),
                cmd.country(), cmd.status(), cmd.capacityM3(), Instant.now(clock));
        if (warehouses.existsByCode(warehouse.getCode())) {
            throw new DuplicateWarehouseCodeException(warehouse.getCode());
        }
        Warehouse saved = warehouses.save(warehouse);
        events.warehouseCreated(saved);
        log.info("Warehouse created id={} code={}", saved.getId(), saved.getCode());
        return saved;
    }

    @Transactional
    public Warehouse update(UUID id, WarehouseCommand cmd) {
        Warehouse warehouse = get(id);
        warehouse.update(cmd.code(), cmd.name(), cmd.addressLine(), cmd.city(), cmd.country(),
                cmd.status(), cmd.capacityM3(), Instant.now(clock));
        if (warehouses.existsByCodeAndIdNot(warehouse.getCode(), id)) {
            throw new DuplicateWarehouseCodeException(warehouse.getCode());
        }
        Warehouse saved = warehouses.save(warehouse);
        events.warehouseUpdated(saved);
        log.info("Warehouse updated id={} status={}", id, saved.getStatus());
        return saved;
    }

    @Transactional(readOnly = true)
    public Warehouse get(UUID id) {
        return warehouses.findById(id).orElseThrow(() -> new WarehouseNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public PageResult<Warehouse> search(String query, WarehouseStatus status, PageQuery pageQuery) {
        return warehouses.search(query, status, pageQuery);
    }

    @Transactional(readOnly = true)
    public List<WarehouseLocation> listLocations(UUID warehouseId) {
        get(warehouseId);
        return locations.findByWarehouseId(warehouseId);
    }

    @Transactional
    public WarehouseLocation addLocation(UUID warehouseId, LocationCommand cmd) {
        get(warehouseId);
        WarehouseLocation location = WarehouseLocation.create(warehouseId, cmd.code(), cmd.zone(), cmd.type(),
                Instant.now(clock));
        if (locations.existsByWarehouseIdAndCode(warehouseId, location.getCode())) {
            throw new DuplicateLocationCodeException(location.getCode());
        }
        return locations.save(location);
    }
}

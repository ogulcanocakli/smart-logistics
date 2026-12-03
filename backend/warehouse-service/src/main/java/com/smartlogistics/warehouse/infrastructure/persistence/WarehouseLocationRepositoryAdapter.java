package com.smartlogistics.warehouse.infrastructure.persistence;

import com.smartlogistics.warehouse.domain.model.WarehouseLocation;
import com.smartlogistics.warehouse.domain.repository.WarehouseLocationRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
class WarehouseLocationRepositoryAdapter implements WarehouseLocationRepository {

    private final SpringDataWarehouseLocationRepository jpa;

    WarehouseLocationRepositoryAdapter(SpringDataWarehouseLocationRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public WarehouseLocation save(WarehouseLocation l) {
        WarehouseLocationEntity e = jpa.findById(l.getId()).orElseGet(() -> new WarehouseLocationEntity(l.getId()));
        e.setWarehouseId(l.getWarehouseId());
        e.setCode(l.getCode());
        e.setZone(l.getZone());
        e.setType(l.getType());
        e.setActive(l.isActive());
        e.setCreatedAt(l.getCreatedAt());
        return toDomain(jpa.saveAndFlush(e));
    }

    @Override
    public List<WarehouseLocation> findByWarehouseId(UUID warehouseId) {
        return jpa.findByWarehouseIdOrderByCodeAsc(warehouseId).stream()
                .map(WarehouseLocationRepositoryAdapter::toDomain).toList();
    }

    @Override
    public boolean existsByWarehouseIdAndCode(UUID warehouseId, String code) {
        return jpa.existsByWarehouseIdAndCode(warehouseId, code);
    }

    private static WarehouseLocation toDomain(WarehouseLocationEntity e) {
        return WarehouseLocation.restore(e.getId(), e.getWarehouseId(), e.getCode(), e.getZone(), e.getType(),
                e.isActive(), e.getCreatedAt(), e.getVersion());
    }
}

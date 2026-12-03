package com.smartlogistics.warehouse.infrastructure.persistence;

import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import com.smartlogistics.warehouse.domain.repository.PageQuery;
import com.smartlogistics.warehouse.domain.repository.PageResult;
import com.smartlogistics.warehouse.domain.repository.WarehouseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
class WarehouseRepositoryAdapter implements WarehouseRepository {

    private static final Set<String> SORTABLE = Set.of("code", "name", "city", "createdAt", "updatedAt");

    private final SpringDataWarehouseRepository jpa;

    WarehouseRepositoryAdapter(SpringDataWarehouseRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Warehouse save(Warehouse w) {
        WarehouseEntity e = jpa.findById(w.getId()).orElseGet(() -> new WarehouseEntity(w.getId()));
        e.setCode(w.getCode());
        e.setName(w.getName());
        e.setAddressLine(w.getAddressLine());
        e.setCity(w.getCity());
        e.setCountry(w.getCountry());
        e.setStatus(w.getStatus());
        e.setCapacityM3(w.getCapacityM3());
        e.setCreatedAt(w.getCreatedAt());
        e.setUpdatedAt(w.getUpdatedAt());
        return toDomain(jpa.saveAndFlush(e));
    }

    @Override
    public Optional<Warehouse> findById(UUID id) {
        return jpa.findById(id).map(WarehouseRepositoryAdapter::toDomain);
    }

    @Override
    public boolean existsByCode(String code) {
        return jpa.existsByCode(code);
    }

    @Override
    public boolean existsByCodeAndIdNot(String code, UUID id) {
        return jpa.existsByCodeAndIdNot(code, id);
    }

    @Override
    public PageResult<Warehouse> search(String query, WarehouseStatus status, PageQuery pq) {
        String pattern = query == null || query.isBlank() ? "%" : "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
        String sortBy = SORTABLE.contains(pq.sortBy()) ? pq.sortBy() : "createdAt";
        Sort sort = Sort.by(pq.descending() ? Sort.Direction.DESC : Sort.Direction.ASC, sortBy);
        Page<WarehouseEntity> page = jpa.search(pattern, status, PageRequest.of(pq.page(), pq.size(), sort));
        return new PageResult<>(page.getContent().stream().map(WarehouseRepositoryAdapter::toDomain).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    private static Warehouse toDomain(WarehouseEntity e) {
        return Warehouse.restore(e.getId(), e.getCode(), e.getName(), e.getAddressLine(), e.getCity(),
                e.getCountry(), e.getStatus(), e.getCapacityM3(), e.getCreatedAt(), e.getUpdatedAt(),
                e.getVersion());
    }
}

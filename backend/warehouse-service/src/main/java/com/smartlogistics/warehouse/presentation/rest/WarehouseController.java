package com.smartlogistics.warehouse.presentation.rest;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.warehouse.application.service.WarehouseService;
import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.model.WarehouseLocation;
import com.smartlogistics.warehouse.domain.model.WarehouseStatus;
import com.smartlogistics.warehouse.domain.repository.PageQuery;
import com.smartlogistics.warehouse.presentation.request.LocationRequest;
import com.smartlogistics.warehouse.presentation.request.WarehouseRequest;
import com.smartlogistics.warehouse.presentation.response.LocationResponse;
import com.smartlogistics.warehouse.presentation.response.PageResponse;
import com.smartlogistics.warehouse.presentation.response.WarehouseResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/warehouses")
@Tag(name = "Warehouses")
public class WarehouseController {

    private final WarehouseService service;

    public WarehouseController(WarehouseService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Depolari listele (arama, filtre ve sayfalama)")
    @RequiresPermission(Permissions.WAREHOUSE_READ)
    public PageResponse<WarehouseResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) WarehouseStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        PageQuery pageQuery = new PageQuery(page, size, parts[0].trim(), desc);
        return PageResponse.from(service.search(q, status, pageQuery).map(WarehouseResponse::from));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Depo detayi")
    @RequiresPermission(Permissions.WAREHOUSE_READ)
    public WarehouseResponse get(@PathVariable UUID id) {
        return WarehouseResponse.from(service.get(id));
    }

    @PostMapping
    @Operation(summary = "Depo olustur")
    @RequiresPermission(Permissions.WAREHOUSE_WRITE)
    public ResponseEntity<WarehouseResponse> create(@Valid @RequestBody WarehouseRequest request) {
        Warehouse created = service.create(request.toCommand());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(WarehouseResponse.from(created));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Depo guncelle")
    @RequiresPermission(Permissions.WAREHOUSE_WRITE)
    public WarehouseResponse update(@PathVariable UUID id, @Valid @RequestBody WarehouseRequest request) {
        return WarehouseResponse.from(service.update(id, request.toCommand()));
    }

    @GetMapping("/{id}/locations")
    @Operation(summary = "Deponun lokasyonlarini listele")
    @RequiresPermission(Permissions.WAREHOUSE_READ)
    public List<LocationResponse> locations(@PathVariable UUID id) {
        return service.listLocations(id).stream().map(LocationResponse::from).toList();
    }

    @PostMapping("/{id}/locations")
    @Operation(summary = "Depoya lokasyon ekle")
    @RequiresPermission(Permissions.WAREHOUSE_WRITE)
    public ResponseEntity<LocationResponse> addLocation(@PathVariable UUID id,
                                                        @Valid @RequestBody LocationRequest request) {
        WarehouseLocation created = service.addLocation(id, request.toCommand());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(LocationResponse.from(created));
    }
}

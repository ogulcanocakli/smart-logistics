package com.smartlogistics.order.presentation.rest;

import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.order.domain.exception.StoreNotFoundException;
import com.smartlogistics.order.application.service.StoreService;
import com.smartlogistics.order.domain.model.Store;
import com.smartlogistics.order.presentation.request.StoreRequest;
import com.smartlogistics.order.presentation.response.StoreResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/stores")
@Tag(name = "Stores")
public class StoreController {

    private final StoreService service;

    public StoreController(StoreService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Magaza listesi")
    @RequiresPermission(Permissions.STORE_READ)
    public List<StoreResponse> list() {
        return service.list().stream().filter(s -> CurrentUser.canAccessStore(s.id())).map(StoreResponse::from).toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Magaza detayi")
    @RequiresPermission(Permissions.STORE_READ)
    public StoreResponse get(@PathVariable UUID id) {
        if (!CurrentUser.canAccessStore(id)) {
            throw new StoreNotFoundException(id);
        }
        return StoreResponse.from(service.get(id));
    }

    @PostMapping
    @Operation(summary = "Magaza (teslimat noktasi) olustur")
    @RequiresPermission(Permissions.STORE_WRITE)
    public ResponseEntity<StoreResponse> create(@Valid @RequestBody StoreRequest request) {
        Store created = service.create(request.code(), request.name(), request.city());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(StoreResponse.from(created));
    }
}

package com.smartlogistics.product.presentation.rest;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.product.application.service.CategoryService;
import com.smartlogistics.product.domain.model.Category;
import com.smartlogistics.product.presentation.request.CategoryRequest;
import com.smartlogistics.product.presentation.response.CategoryResponse;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/categories")
@Tag(name = "Categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Kategori listesi")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public List<CategoryResponse> list() {
        return service.list().stream().map(CategoryResponse::from).toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Kategori detayi")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public CategoryResponse get(@PathVariable UUID id) {
        return CategoryResponse.from(service.get(id));
    }

    @PostMapping
    @Operation(summary = "Kategori olustur")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody CategoryRequest request) {
        Category created = service.create(request.toCommand());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(CategoryResponse.from(created));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Kategori guncelle")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public CategoryResponse update(@PathVariable UUID id, @Valid @RequestBody CategoryRequest request) {
        return CategoryResponse.from(service.update(id, request.toCommand()));
    }
}

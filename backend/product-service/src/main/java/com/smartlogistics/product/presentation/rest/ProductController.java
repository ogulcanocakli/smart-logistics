package com.smartlogistics.product.presentation.rest;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.product.application.service.ProductService;
import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.repository.PageQuery;
import com.smartlogistics.product.presentation.request.ProductRequest;
import com.smartlogistics.product.presentation.response.PageResponse;
import com.smartlogistics.product.presentation.response.ProductResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "Products")
public class ProductController {

    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Urun listesi (arama, filtre ve sayfalama)")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public PageResponse<ProductResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        PageQuery pageQuery = new PageQuery(page, size, parts[0].trim(), desc);
        return PageResponse.from(service.search(q, categoryId, active, pageQuery).map(ProductResponse::from));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Urun detayi")
    @RequiresPermission(Permissions.PRODUCT_READ)
    public ProductResponse get(@PathVariable UUID id) {
        return ProductResponse.from(service.get(id));
    }

    @PostMapping
    @Operation(summary = "Urun olustur")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request) {
        Product created = service.create(request.toCommand());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(ProductResponse.from(created));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Urun guncelle")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
        return ProductResponse.from(service.update(id, request.toCommand()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Urunu pasiflestir (kayit silinmez)")
    @RequiresPermission(Permissions.PRODUCT_WRITE)
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        service.deactivate(id);
        return ResponseEntity.noContent().build();
    }
}

package com.smartlogistics.product.presentation.response;

import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.model.Unit;

import java.time.Instant;
import java.util.UUID;

public record ProductResponse(UUID id, String sku, String barcode, String name, String description,
                              UUID categoryId, Unit unit, boolean active,
                              Instant createdAt, Instant updatedAt, Long version) {

    public static ProductResponse from(Product p) {
        return new ProductResponse(p.getId(), p.getSku(), p.getBarcode(), p.getName(), p.getDescription(),
                p.getCategoryId(), p.getUnit(), p.isActive(), p.getCreatedAt(), p.getUpdatedAt(), p.getVersion());
    }
}

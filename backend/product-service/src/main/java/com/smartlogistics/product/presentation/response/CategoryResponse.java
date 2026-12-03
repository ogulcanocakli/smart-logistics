package com.smartlogistics.product.presentation.response;

import com.smartlogistics.product.domain.model.Category;

import java.time.Instant;
import java.util.UUID;

public record CategoryResponse(UUID id, String name, String description,
                               Instant createdAt, Instant updatedAt, Long version) {

    public static CategoryResponse from(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getDescription(),
                c.getCreatedAt(), c.getUpdatedAt(), c.getVersion());
    }
}

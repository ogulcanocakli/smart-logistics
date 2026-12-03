package com.smartlogistics.order.presentation.response;

import com.smartlogistics.order.domain.model.Store;

import java.time.Instant;
import java.util.UUID;

public record StoreResponse(UUID id, String code, String name, String city, boolean active, Instant createdAt) {

    public static StoreResponse from(Store s) {
        return new StoreResponse(s.id(), s.code(), s.name(), s.city(), s.active(), s.createdAt());
    }
}

package com.smartlogistics.order.domain.model;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** Siparis veren magaza (sinirli teslimat noktasi modeli). */
public record Store(UUID id, String code, String name, String city, boolean active, Instant createdAt,
                    Instant updatedAt, long version) {

    public static Store create(String code, String name, String city, Instant now) {
        return new Store(UUID.randomUUID(), require(code, "code").toUpperCase(Locale.ROOT), require(name, "name"),
                require(city, "city"), true, now, now, 0);
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Store " + field + " must not be blank");
        }
        return value.trim();
    }
}

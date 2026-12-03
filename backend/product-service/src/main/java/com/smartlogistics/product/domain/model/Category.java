package com.smartlogistics.product.domain.model;

import java.time.Instant;
import java.util.UUID;

public class Category {

    private final UUID id;
    private String name;
    private String description;
    private final Instant createdAt;
    private Instant updatedAt;
    private final Long version;

    private Category(UUID id, String name, String description, Instant createdAt, Instant updatedAt, Long version) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    public static Category create(String name, String description, Instant now) {
        return new Category(UUID.randomUUID(), requireName(name), description, now, now, null);
    }

    public static Category restore(UUID id, String name, String description,
                                   Instant createdAt, Instant updatedAt, Long version) {
        return new Category(id, name, description, createdAt, updatedAt, version);
    }

    public void update(String name, String description, Instant now) {
        this.name = requireName(name);
        this.description = description;
        this.updatedAt = now;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Category name must not be blank");
        }
        return name.trim();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}

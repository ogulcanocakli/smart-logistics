package com.smartlogistics.inventory.application.service;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.WarehouseEvents;
import com.smartlogistics.inventory.domain.repository.ReferenceDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * Product ve Warehouse event'lerini yerel referans tablolarina yansitir. Cagri, inbox transaction'i icinde
 * yapilir (islendi kaydi + etki atomik). Su an yalnizca okuma modelidir; stok kurallari bunlara baglanmamistir.
 */
@Service
public class ReferenceDataService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDataService.class);

    private final ReferenceDataRepository refs;
    private final Clock clock;

    public ReferenceDataService(ReferenceDataRepository refs, Clock clock) {
        this.refs = refs;
        this.clock = clock;
    }

    public void onProductCreated(EventEnvelope<ProductEvents.ProductCreated> event) {
        ProductEvents.ProductCreated p = event.payload();
        refs.upsertProduct(p.productId(), p.sku(), p.name(), p.active(), event.occurredAt(), Instant.now(clock));
        log.info("Product reference created productId={} sku={}", p.productId(), p.sku());
    }

    public void onProductUpdated(EventEnvelope<ProductEvents.ProductUpdated> event) {
        ProductEvents.ProductUpdated p = event.payload();
        refs.upsertProduct(p.productId(), p.sku(), p.name(), p.active(), event.occurredAt(), Instant.now(clock));
        log.info("Product reference updated productId={} active={}", p.productId(), p.active());
    }

    public void onProductDeactivated(EventEnvelope<ProductEvents.ProductDeactivated> event) {
        ProductEvents.ProductDeactivated p = event.payload();
        refs.markProductInactive(p.productId(), p.sku(), event.occurredAt(), Instant.now(clock));
        log.info("Product reference deactivated productId={}", p.productId());
    }

    public void onWarehouseCreated(EventEnvelope<WarehouseEvents.WarehouseCreated> event) {
        WarehouseEvents.WarehouseCreated w = event.payload();
        refs.upsertWarehouse(w.warehouseId(), w.code(), w.name(), w.status(), event.occurredAt(), Instant.now(clock));
        log.info("Warehouse reference created warehouseId={} code={}", w.warehouseId(), w.code());
    }

    public void onWarehouseUpdated(EventEnvelope<WarehouseEvents.WarehouseUpdated> event) {
        WarehouseEvents.WarehouseUpdated w = event.payload();
        refs.upsertWarehouse(w.warehouseId(), w.code(), w.name(), w.status(), event.occurredAt(), Instant.now(clock));
        log.info("Warehouse reference updated warehouseId={} status={}", w.warehouseId(), w.status());
    }
}

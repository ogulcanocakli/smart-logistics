package com.smartlogistics.inventory.infrastructure.messaging;

import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.OutboxEventPublisher;
import com.smartlogistics.inventory.application.port.InventoryEventPublisher;
import com.smartlogistics.inventory.domain.model.StockItem;
import com.smartlogistics.inventory.domain.model.StockMovement;
import com.smartlogistics.inventory.domain.model.StockReservation;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class OutboxInventoryEventPublisher implements InventoryEventPublisher {

    private final OutboxEventPublisher outbox;

    OutboxInventoryEventPublisher(OutboxEventPublisher outbox) {
        this.outbox = outbox;
    }

    @Override
    public void stockAdjusted(StockMovement m, StockItem after) {
        // Aggregate = stok kalemi; ayni kalemin event'leri ayni partition'da sirali kalir.
        outbox.publish(Topics.INVENTORY_EVENTS, "StockItem", m.warehouseId() + ":" + m.productId(),
                EventTypes.STOCK_ADJUSTED, EventTypes.V1,
                new InventoryEvents.StockAdjusted(m.id(), m.warehouseId(), m.productId(), m.type().name(),
                        m.quantity(), m.onHandDelta(), after.onHandQuantity(), after.reservedQuantity(),
                        m.referenceId()));
    }

    @Override
    public void inventoryReserved(UUID orderId, UUID warehouseId, List<StockReservation> reservations) {
        // Aggregate anahtari siparis: Reserved -> Released sirasi siparis bazinda korunur (saga icin onemli).
        outbox.publish(Topics.INVENTORY_EVENTS, "StockReservation", orderId.toString(),
                EventTypes.INVENTORY_RESERVED, EventTypes.V1,
                new InventoryEvents.InventoryReserved(orderId, warehouseId, items(reservations)));
    }

    @Override
    public void inventoryReleased(List<StockReservation> released) {
        Map<String, List<StockReservation>> byOrderAndWarehouse = new LinkedHashMap<>();
        for (StockReservation r : released) {
            byOrderAndWarehouse.computeIfAbsent(r.orderId() + "|" + r.warehouseId(), k -> new java.util.ArrayList<>())
                    .add(r);
        }
        byOrderAndWarehouse.values().forEach(lines -> {
            StockReservation first = lines.get(0);
            outbox.publish(Topics.INVENTORY_EVENTS, "StockReservation", first.orderId().toString(),
                    EventTypes.INVENTORY_RELEASED, EventTypes.V1,
                    new InventoryEvents.InventoryReleased(first.orderId(), first.warehouseId(), items(lines)));
        });
    }

    @Override
    public void inventoryReleaseAcknowledged(UUID orderId) {
        outbox.publish(Topics.INVENTORY_EVENTS, "StockReservation", orderId.toString(),
                EventTypes.INVENTORY_RELEASED, EventTypes.V1,
                new InventoryEvents.InventoryReleased(orderId, null, List.of()));
    }

    @Override
    public void inventoryReservationFailed(UUID orderId, UUID warehouseId, String reason, UUID productId,
                                           BigDecimal requested, BigDecimal available) {
        outbox.publish(Topics.INVENTORY_EVENTS, "StockReservation", orderId.toString(),
                EventTypes.INVENTORY_RESERVATION_FAILED, EventTypes.V1,
                new InventoryEvents.InventoryReservationFailed(orderId, warehouseId, reason, productId, requested,
                        available));
    }

    private static List<InventoryEvents.Item> items(List<StockReservation> reservations) {
        return reservations.stream().map(r -> new InventoryEvents.Item(r.productId(), r.quantity())).toList();
    }
}

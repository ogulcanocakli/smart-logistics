package com.smartlogistics.shipment.presentation.response;

import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ShipmentResponse(UUID id, String shipmentNumber, UUID orderId, String orderNumber, UUID warehouseId,
                               UUID storeId, String destinationName, String destinationCity, ShipmentStatus status,
                               Set<ShipmentStatus> allowedNext, String carrier, String vehiclePlate,
                               String driverName, Integer packageCount, Instant dispatchedAt, Instant deliveredAt,
                               String receivedBy, String cancellationReason, List<Item> items, Instant createdAt,
                               Instant updatedAt, long version) {

    public record Item(UUID productId, BigDecimal quantity, String unit) {
    }

    public static ShipmentResponse from(Shipment s) {
        return new ShipmentResponse(s.getId(), s.getShipmentNumber(), s.getOrderId(), s.getOrderNumber(),
                s.getWarehouseId(), s.getStoreId(), s.getDestinationName(), s.getDestinationCity(), s.getStatus(),
                s.getStatus().allowedNext(), s.getCarrier(), s.getVehiclePlate(), s.getDriverName(),
                s.getPackageCount(), s.getDispatchedAt(), s.getDeliveredAt(), s.getReceivedBy(),
                s.getCancellationReason(),
                s.getItems().stream().map(i -> new Item(i.productId(), i.quantity(), i.unit())).toList(),
                s.getCreatedAt(), s.getUpdatedAt(), s.getVersion());
    }
}

package com.smartlogistics.shipment.presentation.response;

import com.smartlogistics.shipment.application.service.ShipmentTimeline;
import com.smartlogistics.shipment.domain.model.DeliveryDocument;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.model.TimelineEntry;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** degraded=true: MongoDB erisilemedi; yalnizca yasam dongusu (PostgreSQL) donuyor, takip noktalari/belge eksik. */
public record TrackingResponse(UUID shipmentId, ShipmentStatus status, boolean degraded, List<Entry> timeline,
                               Delivery delivery) {

    public record Entry(TimelineEntry.Source source, String type, Instant occurredAt, String location,
                        String description, String actor, Map<String, Object> attributes) {
    }

    public record Delivery(String receivedBy, String notes, Instant deliveredAt) {

        static Delivery from(DeliveryDocument d) {
            return d == null ? null : new Delivery(d.receivedBy(), d.notes(), d.deliveredAt());
        }
    }

    public static TrackingResponse from(ShipmentTimeline t) {
        return new TrackingResponse(t.shipmentId(), t.status(), t.degraded(), t.entries().stream()
                .map(e -> new Entry(e.source(), e.type(), e.occurredAt(), e.location(), e.description(), e.actor(),
                        e.attributes().isEmpty() ? null : e.attributes())).toList(),
                Delivery.from(t.deliveryDocument()));
    }
}

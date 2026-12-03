package com.smartlogistics.shipment.presentation.response;

import com.smartlogistics.shipment.domain.model.TrackingEvent;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record TrackingEventResponse(UUID id, String type, Instant occurredAt, String location, String description,
                                    Map<String, Object> attributes) {

    public static TrackingEventResponse from(TrackingEvent e) {
        return new TrackingEventResponse(e.id(), e.type(), e.occurredAt(), e.location(), e.description(),
                e.attributes().isEmpty() ? null : e.attributes());
    }
}

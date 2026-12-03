package com.smartlogistics.shipment.presentation.request;

import com.smartlogistics.shipment.application.command.TrackingEventCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Map;

/** Serbest alanli takip noktasi: type BUYUK_HARF (ornegin CHECKPOINT), attributes duz degerler. */
public record TrackingEventRequest(
        @NotBlank @Size(max = 64) String type,
        @Size(max = 200) String location,
        @Size(max = 500) String description,
        Instant occurredAt,
        Map<String, Object> attributes) {

    public TrackingEventCommand toCommand() {
        return new TrackingEventCommand(type, location, description, occurredAt, attributes);
    }
}

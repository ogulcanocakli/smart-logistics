package com.smartlogistics.shipment.application.command;

import java.time.Instant;
import java.util.Map;

public record TrackingEventCommand(String type, String location, String description, Instant occurredAt,
                                   Map<String, Object> attributes) {
}

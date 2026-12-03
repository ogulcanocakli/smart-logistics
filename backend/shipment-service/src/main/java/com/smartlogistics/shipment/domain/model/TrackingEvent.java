package com.smartlogistics.shipment.domain.model;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Esnek takip noktasi (MongoDB). attributes serbest alanlidir (sicaklik, tarama noktasi, surucu notu vb.);
 * bu tam olarak dokuman modelinin gerekce oldugu veridir. Yasam dongusu durumlari burada DEGIL, PostgreSQL'dedir.
 */
public record TrackingEvent(UUID id, String type, Instant occurredAt, String location, String description,
                            Map<String, Object> attributes) {
}

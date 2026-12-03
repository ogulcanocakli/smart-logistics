package com.smartlogistics.shipment.domain.model;

import java.time.Instant;
import java.util.Map;

/**
 * Birlesik takip zaman cizelgesi satiri. source: LIFECYCLE (PostgreSQL durum gecmisi - yetkili kayit) veya
 * TRACKING (MongoDB esnek takip noktasi).
 */
public record TimelineEntry(Source source, String type, Instant occurredAt, String location, String description,
                            String actor, Map<String, Object> attributes) {

    public enum Source { LIFECYCLE, TRACKING }
}

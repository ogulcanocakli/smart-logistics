package com.smartlogistics.shipment.domain.model;

import java.time.Instant;

/** Durum gecis kaydi (operasyon gecmisi). from ilk kayitta null'dir. */
public record StatusChange(ShipmentStatus from, ShipmentStatus to, String actor, String reason, Instant occurredAt) {
}

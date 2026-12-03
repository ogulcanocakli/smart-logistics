package com.smartlogistics.shipment.application.service;

import com.smartlogistics.shipment.domain.model.DeliveryDocument;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.model.TimelineEntry;

import java.util.List;
import java.util.UUID;

/**
 * Birlesik takip gorunumu: durum gecmisi (PostgreSQL) + esnek takip noktalari (MongoDB) + (teslim edildiyse) belge.
 * {@code degraded}: MongoDB erisilemedi; yalnizca yetkili yasam dongusu verisi donuyor (takip noktalari ve belge eksik).
 */
public record ShipmentTimeline(UUID shipmentId, ShipmentStatus status, List<TimelineEntry> entries,
                               DeliveryDocument deliveryDocument, boolean degraded) {
}

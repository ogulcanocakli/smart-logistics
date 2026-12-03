package com.smartlogistics.shipment.domain.repository;

import com.smartlogistics.shipment.domain.model.TrackingEvent;

import java.util.List;
import java.util.UUID;

/** Esnek takip noktalari (MongoDB). Hata durumunda TrackingStoreUnavailableException firlatir. */
public interface TrackingEventStore {

    void append(UUID shipmentId, TrackingEvent event);

    List<TrackingEvent> findAll(UUID shipmentId);
}

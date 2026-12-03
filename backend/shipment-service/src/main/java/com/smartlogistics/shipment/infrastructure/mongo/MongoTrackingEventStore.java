package com.smartlogistics.shipment.infrastructure.mongo;

import com.smartlogistics.shipment.domain.exception.TrackingStoreUnavailableException;
import com.smartlogistics.shipment.domain.model.TrackingEvent;
import com.smartlogistics.shipment.domain.repository.TrackingEventStore;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * shipment_tracking_events koleksiyonu: sevkiyat basina TEK dokuman, events dizisi (blueprint 14.1).
 * Dizi, belge boyutu siniri asilmasin diye son {@value #MAX_EVENTS} takip noktasiyla sinirlandirilir.
 */
@Repository
class MongoTrackingEventStore implements TrackingEventStore {

    static final String COLLECTION = "shipment_tracking_events";
    static final int MAX_EVENTS = 500;

    private final MongoTemplate mongo;

    MongoTrackingEventStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void append(UUID shipmentId, TrackingEvent event) {
        Document doc = new Document("id", event.id().toString()).append("type", event.type())
                .append("occurredAt", Date.from(event.occurredAt())).append("location", event.location())
                .append("description", event.description())
                .append("attributes", new Document(event.attributes() == null ? Map.of() : event.attributes()));
        try {
            mongo.upsert(Query.query(Criteria.where("_id").is(shipmentId.toString())),
                    new Update().push("events").slice(-MAX_EVENTS).each(doc)
                            .set("updatedAt", new Date()).setOnInsert("shipmentId", shipmentId.toString()),
                    COLLECTION);
        } catch (DataAccessException e) {
            throw new TrackingStoreUnavailableException("Tracking store is unavailable", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<TrackingEvent> findAll(UUID shipmentId) {
        Document doc;
        try {
            doc = mongo.findById(shipmentId.toString(), Document.class, COLLECTION);
        } catch (DataAccessException e) {
            throw new TrackingStoreUnavailableException("Tracking store is unavailable", e);
        }
        if (doc == null) {
            return List.of();
        }
        List<TrackingEvent> events = new ArrayList<>();
        for (Document e : doc.getList("events", Document.class, List.of())) {
            Document attrs = e.get("attributes", Document.class);
            events.add(new TrackingEvent(UUID.fromString(e.getString("id")), e.getString("type"),
                    ((Date) e.get("occurredAt")).toInstant(), e.getString("location"), e.getString("description"),
                    attrs == null ? Map.of() : new LinkedHashMap<>(attrs)));
        }
        return events;
    }
}

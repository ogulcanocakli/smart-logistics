package com.smartlogistics.shipment.infrastructure.mongo;

import com.smartlogistics.shipment.domain.exception.TrackingStoreUnavailableException;
import com.smartlogistics.shipment.domain.model.DeliveryDocument;
import com.smartlogistics.shipment.domain.repository.DeliveryDocumentStore;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/** delivery_documents koleksiyonu: _id = shipmentId; save() idempotent upsert'tur (yeniden deneme guvenli). */
@Repository
class MongoDeliveryDocumentStore implements DeliveryDocumentStore {

    static final String COLLECTION = "delivery_documents";

    private final MongoTemplate mongo;

    MongoDeliveryDocumentStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void save(DeliveryDocument d) {
        try {
            mongo.upsert(Query.query(Criteria.where("_id").is(d.shipmentId().toString())),
                    new Update().set("shipmentId", d.shipmentId().toString()).set("orderId", d.orderId().toString())
                            .set("receivedBy", d.receivedBy()).set("notes", d.notes())
                            .set("deliveredAt", Date.from(d.deliveredAt())).set("createdAt", Date.from(d.createdAt())),
                    COLLECTION);
        } catch (DataAccessException e) {
            throw new TrackingStoreUnavailableException("Delivery document store is unavailable", e);
        }
    }

    @Override
    public Optional<DeliveryDocument> find(UUID shipmentId) {
        Document doc;
        try {
            doc = mongo.findById(shipmentId.toString(), Document.class, COLLECTION);
        } catch (DataAccessException e) {
            throw new TrackingStoreUnavailableException("Delivery document store is unavailable", e);
        }
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of(new DeliveryDocument(UUID.fromString(doc.getString("shipmentId")),
                UUID.fromString(doc.getString("orderId")), doc.getString("receivedBy"), doc.getString("notes"),
                ((Date) doc.get("deliveredAt")).toInstant(), ((Date) doc.get("createdAt")).toInstant()));
    }
}

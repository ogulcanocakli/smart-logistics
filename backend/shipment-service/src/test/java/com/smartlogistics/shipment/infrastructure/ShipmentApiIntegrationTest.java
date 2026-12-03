package com.smartlogistics.shipment.infrastructure;

import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.shipment.application.service.ShipmentSagaService;
import com.smartlogistics.shipment.domain.exception.TrackingStoreUnavailableException;
import com.smartlogistics.shipment.domain.model.TrackingEvent;
import com.smartlogistics.shipment.domain.repository.DeliveryDocumentStore;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import com.smartlogistics.shipment.domain.repository.TrackingEventStore;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class ShipmentApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired MongoTemplate mongo;
    @Autowired ShipmentSagaService saga;
    @Autowired PlatformTransactionManager tm;
    @Autowired ShipmentRepository repository;
    @MockitoSpyBean DeliveryDocumentStore deliveryDocuments;
    @MockitoSpyBean TrackingEventStore trackingStore;

    private static final String DISPATCH = "{\"carrier\":\"Carrier A\",\"vehiclePlate\":\"34 ABC 123\","
            + "\"driverName\":\"Ali Veli\",\"packageCount\":3}";

    private UUID createdShipment(UUID orderId) {
        ShipmentTestSupport.orderConfirmed(tm, saga, orderId, "4");
        return repository.findByOrderId(orderId).orElseThrow().getId();
    }

    private UUID readyShipment(UUID orderId) {
        UUID id = createdShipment(orderId);
        ShipmentTestSupport.orderReady(tm, saga, orderId);
        return id;
    }

    private UUID dispatchedShipment() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID id = readyShipment(orderId);
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isOk());
        return id;
    }

    private ResultActions track(UUID id, String json) throws Exception {
        return mvc.perform(post("/api/v1/shipments/{id}/tracking", id).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private List<String> outboxTypes(UUID shipmentId) {
        return jdbc.sql("SELECT event_type FROM outbox_events WHERE aggregate_id = :id ORDER BY seq")
                .param("id", shipmentId.toString()).query(String.class).list();
    }

    // ------------------------------------------------------------------ yasam dongusu

    @Test
    void fullLifecycleFromPlanningToDeliveryWithTrackingTimeline() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID id = createdShipment(orderId);

        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.shipmentNumber").value(org.hamcrest.Matchers.matchesPattern("SHP-\\d{8}-\\d{6}")))
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.destinationCity").value("Istanbul"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.allowedNext", hasSize(2)));

        // siparis hazirlanmadan sevk edilemez
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("has not been prepared")));

        ShipmentTestSupport.orderReady(tm, saga, orderId);
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.carrier").value("Carrier A")).andExpect(jsonPath("$.packageCount").value(3))
                .andExpect(jsonPath("$.dispatchedAt").isNotEmpty());
        // tekrar sevk: idempotent, yeni event yok, bilgiler degismez
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"Other\",\"vehiclePlate\":\"06 XYZ 999\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.carrier").value("Carrier A"));

        // yoldayken serbest alanli takip noktalari (MongoDB)
        track(id, "{\"type\":\"CHECKPOINT\",\"location\":\"Gebze Hub\",\"description\":\"Scanned at hub\","
                + "\"attributes\":{\"temperatureC\":4.5,\"sealed\":true,\"driverNote\":\"all good\"}}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.attributes.temperatureC").value(4.5))
                .andExpect(jsonPath("$.type").value("CHECKPOINT"));
        track(id, "{\"type\":\"TEMPERATURE_READING\",\"attributes\":{\"temperatureC\":5.1}}").andExpect(status().isCreated());

        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receivedBy\":\"Store Manager\",\"notes\":\"No damage\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.receivedBy").value("Store Manager"));
        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receivedBy\":\"Someone Else\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receivedBy").value("Store Manager"));

        // birlesik zaman cizelgesi: yasam dongusu (PostgreSQL) + takip noktalari (MongoDB), zamana gore sirali
        mvc.perform(get("/api/v1/shipments/{id}/tracking", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.degraded").value(false))
                .andExpect(jsonPath("$.timeline", hasSize(6)))
                .andExpect(jsonPath("$.timeline[0].type").value("SHIPMENT_CREATED"))
                .andExpect(jsonPath("$.timeline[0].source").value("LIFECYCLE"))
                .andExpect(jsonPath("$.timeline[1].type").value("READY_FOR_DISPATCH"))
                .andExpect(jsonPath("$.timeline[2].type").value("DISPATCHED"))
                .andExpect(jsonPath("$.timeline[3].type").value("CHECKPOINT"))
                .andExpect(jsonPath("$.timeline[3].source").value("TRACKING"))
                .andExpect(jsonPath("$.timeline[3].location").value("Gebze Hub"))
                .andExpect(jsonPath("$.timeline[3].attributes.sealed").value(true))
                .andExpect(jsonPath("$.timeline[4].type").value("TEMPERATURE_READING"))
                .andExpect(jsonPath("$.timeline[5].type").value("DELIVERED"))
                .andExpect(jsonPath("$.delivery.receivedBy").value("Store Manager"))
                .andExpect(jsonPath("$.delivery.notes").value("No damage"));

        // olaylar: yalnizca gercek degisiklikler icin, sirayla
        assertThat(outboxTypes(id)).containsExactly("ShipmentCreated", "ShipmentDispatched", "ShipmentDelivered");
        assertThat(jdbc.sql("SELECT to_status FROM shipment_status_history WHERE shipment_id = :id ORDER BY seq")
                .param("id", id).query(String.class).list()).containsExactly("CREATED", "READY", "DISPATCHED", "DELIVERED");
    }

    @Test
    void mongoDocumentsFollowTheDocumentedShape() throws Exception {
        UUID id = dispatchedShipment();
        track(id, "{\"type\":\"CHECKPOINT\",\"location\":\"WAREHOUSE-IST-01\",\"description\":\"Shipment picked up\"}")
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"receivedBy\":\"Receiver\"}")).andExpect(status().isOk());

        Document tracking = mongo.findById(id.toString(), Document.class, "shipment_tracking_events");
        assertThat(tracking).isNotNull();
        assertThat(tracking.getString("shipmentId")).isEqualTo(id.toString());
        List<Document> events = tracking.getList("events", Document.class);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getString("type")).isEqualTo("CHECKPOINT");
        assertThat(events.get(0).get("occurredAt")).isInstanceOf(Date.class);
        assertThat(events.get(0).getString("location")).isEqualTo("WAREHOUSE-IST-01");

        Document delivery = mongo.findById(id.toString(), Document.class, "delivery_documents");
        assertThat(delivery).isNotNull();
        assertThat(delivery.getString("receivedBy")).isEqualTo("Receiver");
        assertThat(delivery.getString("orderId")).isNotBlank();
    }

    // ------------------------------------------------------------------ takip noktasi kurallari

    @Test
    void trackingPointsOnlyWhileInTransitAndWithValidFreeFormData() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID id = readyShipment(orderId);
        track(id, "{\"type\":\"CHECKPOINT\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("DISPATCHED")));
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isOk());

        track(id, "{\"type\":\"checkpoint\"}").andExpect(status().isBadRequest());
        track(id, "{\"type\":\"CHECKPOINT\",\"attributes\":{\"nested\":{\"a\":1}}}").andExpect(status().isBadRequest());
        track(id, "{\"type\":\"CHECKPOINT\",\"attributes\":{\"$set\":\"x\"}}").andExpect(status().isBadRequest());
        track(id, "{\"type\":\"CHECKPOINT\",\"attributes\":{\"a.b\":\"x\"}}").andExpect(status().isBadRequest());
        track(id, "{\"type\":\"CHECKPOINT\",\"occurredAt\":\"" + Instant.now().plusSeconds(3600) + "\"}")
                .andExpect(status().isBadRequest());
        track(id, "{\"location\":\"x\"}").andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/shipments/{id}/tracking", id)).andExpect(jsonPath("$.timeline", hasSize(3)));
    }

    @Test
    void trackingDocumentKeepsOnlyTheMostRecentEvents() {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 505; i++) {
            trackingStore.append(id, new TrackingEvent(UUID.randomUUID(), "CHECKPOINT",
                    Instant.parse("2026-12-03T12:00:00Z").plusSeconds(i), "loc-" + i, null, Map.of("seq", i)));
        }

        List<TrackingEvent> events = trackingStore.findAll(id);

        assertThat(events).hasSize(500);
        assertThat(events.get(0).location()).isEqualTo("loc-5");
        assertThat(events.get(499).location()).isEqualTo("loc-504");
    }

    // ------------------------------------------------------------------ MongoDB kesintisi: Postgres durumu bozulmaz

    @Test
    void deliveryFailsCleanlyWhenTheDocumentStoreIsDownAndSucceedsOnRetry() throws Exception {
        UUID id = dispatchedShipment();
        doThrow(new TrackingStoreUnavailableException("mongo down", new RuntimeException()))
                .when(deliveryDocuments).save(any());

        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receivedBy\":\"Receiver\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.title").value("Tracking store unavailable"));

        // hicbir sey degismedi: durum, gecmis ve event
        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(jsonPath("$.status").value("DISPATCHED"));
        assertThat(outboxTypes(id)).containsExactly("ShipmentCreated", "ShipmentDispatched");
        assertThat(mongo.findById(id.toString(), Document.class, "delivery_documents")).isNull();

        // Mongo geri geldi: ayni istek yeniden denenir
        org.mockito.Mockito.reset(deliveryDocuments);
        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receivedBy\":\"Receiver\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERED"));
        assertThat(outboxTypes(id)).containsExactly("ShipmentCreated", "ShipmentDispatched", "ShipmentDelivered");
    }

    @Test
    void trackingPointFailsWith503WhenTheTrackingStoreIsDown() throws Exception {
        UUID id = dispatchedShipment();
        doThrow(new TrackingStoreUnavailableException("mongo down", new RuntimeException()))
                .when(trackingStore).append(any(), any());

        track(id, "{\"type\":\"CHECKPOINT\"}").andExpect(status().isServiceUnavailable());

        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(jsonPath("$.status").value("DISPATCHED"));
    }

    @Test
    void trackingViewDegradesToTheLifecycleWhenMongoIsDown() throws Exception {
        UUID id = dispatchedShipment();
        mvc.perform(get("/api/v1/shipments/{id}/tracking", id)).andExpect(jsonPath("$.degraded").value(false));
        doThrow(new TrackingStoreUnavailableException("mongo down", new RuntimeException()))
                .when(trackingStore).findAll(any());

        mvc.perform(get("/api/v1/shipments/{id}/tracking", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.degraded").value(true))
                .andExpect(jsonPath("$.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.timeline", hasSize(3)))
                .andExpect(jsonPath("$.timeline[2].type").value("DISPATCHED"));
    }

    @Test
    void anOrphanDeliveryDocumentIsNeverShownForAShipmentThatIsNotDelivered() throws Exception {
        // Postgres commit'i basarisiz olursa MongoDB'de yetim belge kalabilir; yetkili durum PostgreSQL'dedir.
        UUID id = dispatchedShipment();
        mongo.save(new Document("_id", id.toString()).append("shipmentId", id.toString())
                .append("orderId", UUID.randomUUID().toString()).append("receivedBy", "Ghost")
                .append("deliveredAt", new Date()).append("createdAt", new Date()), "delivery_documents");

        mvc.perform(get("/api/v1/shipments/{id}/tracking", id)).andExpect(jsonPath("$.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.delivery").doesNotExist());
    }

    // ------------------------------------------------------------------ iptal, olusturma, sorgulama

    @Test
    void cancellationBeforeDispatchCancelsTheShipmentOnceAndDispatchIsThenRejected() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID id = readyShipment(orderId);

        ShipmentTestSupport.orderCancellation(tm, saga, orderId, "customer cancelled");
        ShipmentTestSupport.orderCancellation(tm, saga, orderId, "customer cancelled"); // tekrar: idempotent

        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationReason").value("customer cancelled"));
        assertThat(outboxTypes(id)).containsExactly("ShipmentCreated", "ShipmentCancelled");
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isConflict());
    }

    @Test
    void aDispatchedShipmentIsNotCancelledByALateCancellationRequest() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID id = readyShipment(orderId);
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                .andExpect(status().isOk());

        ShipmentTestSupport.orderCancellation(tm, saga, orderId, "too late");

        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(jsonPath("$.status").value("DISPATCHED"));
        assertThat(outboxTypes(id)).doesNotContain("ShipmentCancelled");
    }

    @Test
    void duplicateOrderConfirmedKeepsOneShipmentAndReannouncesIt() {
        UUID orderId = UUID.randomUUID();
        ShipmentTestSupport.orderConfirmed(tm, saga, orderId, "4");
        ShipmentTestSupport.orderConfirmed(tm, saga, orderId, "4"); // farkli eventId, ayni siparis

        UUID id = repository.findByOrderId(orderId).orElseThrow().getId();
        assertThat(jdbc.sql("SELECT count(*) FROM shipments WHERE order_id = :id").param("id", orderId)
                .query(Long.class).single()).isEqualTo(1);
        assertThat(outboxTypes(id)).containsExactly("ShipmentCreated", "ShipmentCreated");
    }

    @Test
    void listFiltersByStatusAndOrderAndValidatesParameters() throws Exception {
        UUID orderId = UUID.randomUUID();
        createdShipment(orderId);
        readyShipment(UUID.randomUUID());

        mvc.perform(get("/api/v1/shipments").param("orderId", orderId.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].items", hasSize(1)));
        mvc.perform(get("/api/v1/shipments").param("status", "READY")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isNotEmpty());
        mvc.perform(get("/api/v1/shipments")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/shipments").param("status", "BOGUS")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/shipments").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/shipments/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/shipments/{id}/tracking", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content(DISPATCH)).andExpect(status().isNotFound());
    }

    @Test
    void invalidDispatchAndDeliveryRequestsAreRejected() throws Exception {
        UUID id = readyShipment(UUID.randomUUID());
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"carrier\":\"\",\"vehiclePlate\":\"\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isNotEmpty());
        mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"carrier\":\"C\",\"vehiclePlate\":\"P\",\"packageCount\":0}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/shipments/{id}", id)).andExpect(jsonPath("$.status").value("READY"));

        // henuz sevk edilmemis sevkiyat teslim edilemez
        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"receivedBy\":\"x\"}")).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/shipments/{id}/deliver", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"receivedBy\":\"\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void staleUpdateIsRejectedInsteadOfOverwritingNewerState() {
        UUID orderId = UUID.randomUUID();
        UUID id = createdShipment(orderId);
        var first = repository.findById(id).orElseThrow();
        var second = repository.findById(id).orElseThrow();

        first.markReady("saga", Instant.now());
        repository.update(first);
        second.cancel("late writer", "saga", Instant.now());

        assertThatThrownBy(() -> repository.update(second)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(repository.findById(id).orElseThrow().getStatus().name()).isEqualTo("READY");
        assertThat(jdbc.sql("SELECT count(*) FROM shipment_status_history WHERE shipment_id = :id").param("id", id)
                .query(Long.class).single()).as("rejected update must not leave history").isEqualTo(2);
    }
}

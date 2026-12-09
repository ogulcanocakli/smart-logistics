package com.smartlogistics.search.infrastructure;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.messaging.DirectEventProcessing;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.search.AbstractIntegrationTest;
import com.smartlogistics.search.EsTestClient;
import com.smartlogistics.search.TestEvents;
import com.smartlogistics.search.application.projection.ProjectionHandlers;
import com.smartlogistics.search.application.projection.ProjectionUpdate;
import com.smartlogistics.search.application.projection.ProjectionWriter;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import com.smartlogistics.search.infrastructure.elasticsearch.SearchUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Projection'larin Elasticsearch uzerindeki gercek davranisi: sira bagimsizlik, tekrar dayanikliligi, strict mapping. */
class ProjectionIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired ProjectionWriter writer;

    private final EventDispatcher dispatcher = new EventDispatcher(new EventSerializer(), new DirectEventProcessing());

    @BeforeEach
    void clean() {
        EsTestClient.clearAll();
    }

    private com.smartlogistics.messaging.EventHandlers handlers() {
        return ProjectionHandlers.create(writer::applyToAliases);
    }

    private void apply(EventEnvelope<?> envelope) {
        dispatcher.dispatch("test", TestEvents.json(envelope), handlers());
    }

    @Test
    void anOrderDocumentIsAssembledFromItsLifecycleEvents() {
        UUID order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), product = UUID.randomUUID();

        apply(TestEvents.orderCreated(order, "ORD-100", store, wh, product, "4", T0));
        apply(TestEvents.orderConfirmed(order, "ORD-100", store, wh, "Kadikoy Magaza", T0.plusSeconds(1)));

        JsonNode doc = EsTestClient.source("orders", order.toString());
        assertThat(doc.path("status").asString()).isEqualTo("CONFIRMED");
        assertThat(doc.path("orderNumber").asString()).isEqualTo("ORD-100");
        assertThat(doc.path("storeName").asString()).isEqualTo("Kadikoy Magaza");
        assertThat(doc.path("items").get(0).path("productId").asString()).isEqualTo(product.toString());
        assertThat(doc.path("totalQuantity").asDouble()).isEqualTo(4.0);
    }

    @Test
    void lifecycleEventsArrivingOutOfOrderStillEndInTheLatestStatusWithAllFields() {
        UUID order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), product = UUID.randomUUID();
        UUID shipment = UUID.randomUUID();

        // Teslim, olusturma ve onaydan ONCE geldi (ornegin yeniden oynatma / partition farki)
        apply(TestEvents.orderDelivered(order, "ORD-200", shipment, store, T0.plusSeconds(30)));
        apply(TestEvents.orderCreated(order, "ORD-200", store, wh, product, "1", T0));
        apply(TestEvents.orderConfirmed(order, "ORD-200", store, wh, "Kadikoy", T0.plusSeconds(1)));
        apply(TestEvents.orderShipped(order, "ORD-200", shipment, store, T0.plusSeconds(20)));

        JsonNode doc = EsTestClient.source("orders", order.toString());
        assertThat(doc.path("status").asString()).as("status never moves backwards").isEqualTo("DELIVERED");
        assertThat(doc.path("statusRank").asInt()).isEqualTo(6);
        assertThat(doc.path("orderNumber").asString()).isEqualTo("ORD-200");
        assertThat(doc.path("createdAt").asString()).isNotBlank();
        assertThat(doc.path("items")).hasSize(1);
        assertThat(doc.path("shipmentId").asString()).isEqualTo(shipment.toString());
    }

    @Test
    void applyingTheSameEventsAgainChangesNothing() {
        UUID order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), product = UUID.randomUUID();
        List<EventEnvelope<?>> events = List.of(TestEvents.orderCreated(order, "ORD-300", store, wh, product, "2", T0),
                TestEvents.orderConfirmed(order, "ORD-300", store, wh, "Kadikoy", T0.plusSeconds(1)),
                TestEvents.orderCancellationRequested(order, wh, T0.plusSeconds(2)),
                TestEvents.orderCancelled(order, "ORD-300", store, T0.plusSeconds(3)));
        events.forEach(this::apply);
        JsonNode first = EsTestClient.source("orders", order.toString());

        events.forEach(this::apply); // tekrar teslim (Kafka yeniden teslimi / rebuild ile canli ust uste binmesi)
        events.forEach(this::apply);

        assertThat(EsTestClient.source("orders", order.toString())).isEqualTo(first);
        assertThat(first.path("status").asString()).isEqualTo("CANCELLED");
        assertThat(EsTestClient.count("orders")).isEqualTo(1);
    }

    @Test
    void aShipmentBecomesReadyBeforeItsCreationEventArrivesAndIsCompletedLater() {
        UUID shipment = UUID.randomUUID(), order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID();

        apply(TestEvents.orderReady(order, "ORD-400", shipment, T0.plusSeconds(5)));
        apply(TestEvents.shipmentCreated(shipment, "SHP-400", order, "ORD-400", wh, store, T0));
        apply(TestEvents.shipmentDispatched(shipment, order, "Carrier A", "34 ABC 400", T0.plusSeconds(10)));

        JsonNode doc = EsTestClient.source("shipments", shipment.toString());
        assertThat(doc.path("status").asString()).isEqualTo("DISPATCHED");
        assertThat(doc.path("shipmentNumber").asString()).isEqualTo("SHP-400");
        assertThat(doc.path("storeId").asString()).isEqualTo(store.toString());
        assertThat(doc.path("carrier").asString()).isEqualTo("Carrier A");
        assertThat(doc.path("vehiclePlate").asString()).isEqualTo("34 ABC 400");
        // CREATED (1) READY (2)'den sonra gelse de durumu geriye almaz
        assertThat(doc.path("statusRank").asInt()).isEqualTo(3);
    }

    @Test
    void theNewestProductImageWinsAndStaleEventsAreIgnored() {
        UUID product = UUID.randomUUID();
        UUID category = UUID.randomUUID();

        apply(TestEvents.productUpdated(product, "SKU-9", null, "Laptop Pro", null, true, T0.plusSeconds(10)));
        apply(TestEvents.productCreated(product, "SKU-9", "8690000000099", "Laptop", category, T0)); // eski olay

        JsonNode doc = EsTestClient.source("products", product.toString());
        assertThat(doc.path("name").asString()).isEqualTo("Laptop Pro");
        assertThat(doc.path("barcode").isNull() || doc.path("barcode").isMissingNode()).isTrue();
        assertThat(doc.path("categoryId").isNull() || doc.path("categoryId").isMissingNode()).isTrue();

        apply(TestEvents.productDeactivated(product, "SKU-9", T0.plusSeconds(20)));
        assertThat(EsTestClient.source("products", product.toString()).path("active").asBoolean()).isFalse();
        apply(TestEvents.productUpdated(product, "SKU-9", null, "Laptop Pro", null, true, T0.plusSeconds(15))); // eski
        assertThat(EsTestClient.source("products", product.toString()).path("active").asBoolean()).isFalse();
    }

    @Test
    void aBarcodeRemovedInALaterUpdateIsRemovedFromTheIndex() {
        UUID product = UUID.randomUUID();
        apply(TestEvents.productCreated(product, "SKU-10", "8690000000010", "Mouse", null, T0));
        apply(TestEvents.productUpdated(product, "SKU-10", null, "Mouse", null, true, T0.plusSeconds(1)));

        EsTestClient.refresh(); // arama yenilemeden sonra yapilmali (varsayilan yenileme 1 sn)
        String query = "{\"query\":{\"term\":{\"barcode\":\"8690000000010\"}}}";
        assertThat(EsTestClient.call("POST", "/products/_search", query)).contains("\"value\":0");
    }

    @Test
    void strictMappingRejectsUnknownFieldsInsteadOfSilentlyCreatingThem() {
        ProjectionUpdate bad = ProjectionUpdate.latest(IndexEntity.PRODUCTS, UUID.randomUUID().toString(),
                Map.of("surpriseField", "x"), 1L);

        assertThatThrownBy(() -> writer.applyToAliases(List.of(bad))).isInstanceOf(SearchUnavailableException.class)
                .hasMessageContaining("Bulk item failed");
    }
}

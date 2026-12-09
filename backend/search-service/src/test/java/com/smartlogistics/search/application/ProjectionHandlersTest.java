package com.smartlogistics.search.application;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.messaging.DirectEventProcessing;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.messaging.NonRetryableEventException;
import com.smartlogistics.search.TestEvents;
import com.smartlogistics.search.application.projection.ProjectionHandlers;
import com.smartlogistics.search.application.projection.ProjectionUpdate;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Olay -> indeks guncellemesi esleme tablosu (Elasticsearch gerekmez). */
class ProjectionHandlersTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    private final List<ProjectionUpdate> sink = new ArrayList<>();
    private final EventDispatcher dispatcher = new EventDispatcher(new EventSerializer(), new DirectEventProcessing());
    private final com.smartlogistics.messaging.EventHandlers handlers = ProjectionHandlers.create(sink::addAll);

    private void feed(EventEnvelope<?> envelope) {
        dispatcher.dispatch("test", TestEvents.json(envelope), handlers);
    }

    @Test
    void orderCreatedBuildsTheDocumentWithItemsAndTotals() {
        UUID order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID(), product = UUID.randomUUID();

        feed(TestEvents.orderCreated(order, "ORD-1", store, wh, product, "2.5", T0));

        assertThat(sink).singleElement().satisfies(u -> {
            assertThat(u.entity()).isEqualTo(IndexEntity.ORDERS);
            assertThat(u.id()).isEqualTo(order.toString());
            assertThat(u.status()).isEqualTo("RESERVING_STOCK");
            assertThat(u.rank()).isEqualTo(1);
            assertThat(u.latestWins()).isFalse();
            assertThat(u.fields()).containsEntry("orderNumber", "ORD-1").containsEntry("storeId", store.toString())
                    .containsEntry("warehouseId", wh.toString()).containsEntry("itemCount", 1)
                    .containsEntry("totalQuantity", 2.5).containsKey("createdAt").containsKey("items");
        });
    }

    @Test
    void orderStatusRanksOnlyMoveForwardAndTerminalStatesOutrankEverything() {
        UUID order = UUID.randomUUID(), store = UUID.randomUUID(), shipment = UUID.randomUUID(), wh = UUID.randomUUID();
        feed(TestEvents.orderConfirmed(order, "ORD-1", store, wh, "Kadikoy", T0));
        feed(TestEvents.orderCancellationRequested(order, wh, T0));
        feed(TestEvents.orderReady(order, "ORD-1", shipment, T0));
        feed(TestEvents.orderShipped(order, "ORD-1", shipment, store, T0));
        feed(TestEvents.orderDelivered(order, "ORD-1", shipment, store, T0));
        feed(TestEvents.orderCancelled(order, "ORD-1", store, T0));
        feed(TestEvents.orderFailed(order, "ORD-1", store, T0));

        List<ProjectionUpdate> orders = sink.stream().filter(u -> u.entity() == IndexEntity.ORDERS).toList();
        assertThat(orders).extracting(ProjectionUpdate::status).containsExactly("CONFIRMED", "CANCELLATION_PENDING",
                "READY_FOR_SHIPMENT", "SHIPPED", "DELIVERED", "CANCELLED", "FAILED");
        assertThat(orders).extracting(ProjectionUpdate::rank).containsExactly(2, 3, 4, 5, 6, 8, 9);
    }

    @Test
    void orderReadyForShipmentAlsoMarksTheShipmentReady() {
        UUID order = UUID.randomUUID(), shipment = UUID.randomUUID();

        feed(TestEvents.orderReady(order, "ORD-1", shipment, T0));

        assertThat(sink).hasSize(2);
        assertThat(sink).anySatisfy(u -> {
            assertThat(u.entity()).isEqualTo(IndexEntity.SHIPMENTS);
            assertThat(u.id()).isEqualTo(shipment.toString());
            assertThat(u.status()).isEqualTo("READY");
            assertThat(u.rank()).isEqualTo(2);
        });
    }

    @Test
    void shipmentLifecycleCarriesCarrierAndDeliveryDetails() {
        UUID shipment = UUID.randomUUID(), order = UUID.randomUUID(), store = UUID.randomUUID(), wh = UUID.randomUUID();
        feed(TestEvents.shipmentCreated(shipment, "SHP-1", order, "ORD-1", wh, store, T0));
        feed(TestEvents.shipmentDispatched(shipment, order, "Carrier A", "34 ABC 123", T0.plusSeconds(60)));
        feed(TestEvents.shipmentDelivered(shipment, order, T0.plusSeconds(120)));

        assertThat(sink).extracting(ProjectionUpdate::status).containsExactly("CREATED", "DISPATCHED", "DELIVERED");
        assertThat(sink.get(0).fields()).containsEntry("shipmentNumber", "SHP-1").containsEntry("orderNumber", "ORD-1")
                .containsEntry("storeId", store.toString());
        assertThat(sink.get(1).fields()).containsEntry("carrier", "Carrier A").containsEntry("vehiclePlate", "34 ABC 123")
                .containsEntry("packageCount", 3);
        assertThat(sink.get(2).fields()).containsEntry("receivedBy", "Store Manager").containsKey("deliveredAt");
    }

    @Test
    void oldShipmentCreatedMessagesWithoutNewFieldsAreStillHandled() {
        UUID shipment = UUID.randomUUID(), order = UUID.randomUUID(), wh = UUID.randomUUID();

        feed(TestEvents.shipmentCreated(shipment, "SHP-1", order, null, wh, null, T0));

        assertThat(sink).singleElement().satisfies(u -> assertThat(u.fields()).doesNotContainKeys("orderNumber", "storeId")
                .containsEntry("shipmentNumber", "SHP-1"));
    }

    @Test
    void productUpdatesAreFullImagesWhereMissingFieldsExplicitlyClearThePreviousValue() {
        UUID product = UUID.randomUUID();
        feed(TestEvents.productCreated(product, "SKU-1", "8690000000017", "Laptop", UUID.randomUUID(), T0));
        feed(TestEvents.productUpdated(product, "SKU-1", null, "Laptop Pro", null, true, T0.plusSeconds(1)));
        feed(TestEvents.productDeactivated(product, "SKU-1", T0.plusSeconds(2)));

        assertThat(sink).allSatisfy(u -> assertThat(u.latestWins()).isTrue());
        assertThat(sink.get(1).fields()).containsEntry("barcode", null).containsEntry("categoryId", null)
                .containsEntry("name", "Laptop Pro");
        assertThat(sink.get(2).fields()).containsOnly(java.util.Map.entry("active", false));
        assertThat(sink.get(0).at()).isLessThan(sink.get(1).at()).isLessThan(sink.get(2).at());
    }

    @Test
    void unrelatedEventTypesAreIgnoredAndBrokenMessagesAreNotRetried() {
        feed(TestEvents.envelope("StockAdjusted", "StockItem", UUID.randomUUID(), T0, java.util.Map.of("x", 1)));
        assertThat(sink).isEmpty();

        assertThatThrownBy(() -> dispatcher.dispatch("test", "{not json", handlers))
                .isInstanceOf(NonRetryableEventException.class);
    }
}

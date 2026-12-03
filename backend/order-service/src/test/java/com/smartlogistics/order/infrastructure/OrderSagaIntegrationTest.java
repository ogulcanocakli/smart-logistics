package com.smartlogistics.order.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Saga orchestration: Inventory cevaplari gercek Kafka uzerinden simule edilir; siparis durumlari, saga durumu,
 * yayinlanan event'ler ve gecis gecmisi dogrulanir. (Order <-> Inventory uctan uca akis: docker-compose smoke test.)
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {
        "messaging.outbox.relay.poll-interval=100ms",
        "messaging.outbox.min-backoff=200ms",
        "messaging.outbox.max-backoff=1s",
        "messaging.consumer.max-retries=3",
        "messaging.consumer.initial-interval=100ms",
        "messaging.consumer.max-interval=500ms",
        "spring.kafka.consumer.group-id=order-saga-test"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OrderSagaIntegrationTest extends SagaTestBase {

    @BeforeEach
    void warmUp() {
        warmUpConsumer();
    }

    @Test
    void successfulFlowRunsFromReservationThroughShipmentToDelivery() throws Exception {
        UUID orderId = createOrder();

        // 1) OrderCreated Kafka'ya cikar (Inventory bunu tuketecek)
        List<ConsumerRecord<String, String>> created = published(orderId, "OrderCreated", 1);
        assertThat(created).hasSize(1);
        assertThat((String) JsonPath.read(created.get(0).value(), "$.payload.orderId")).isEqualTo(orderId.toString());
        assertThat(KafkaTestSupport.header(created.get(0), "eventType")).isEqualTo("OrderCreated");

        // 2) Inventory rezerve etti -> CONFIRMED; saga sevkiyatin planlanmasini (kendi zaman asimiyla) bekler
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");
        assertThat(saga(orderId)).containsEntry("step", "SHIPMENT_CREATION").containsEntry("status", "RUNNING");
        assertThat(saga(orderId).get("deadline_at")).isNotNull();
        // Shipment Service'in sevkiyati planlayabilmesi icin teslimat noktasi ve kalemler OrderConfirmed'da tasinir
        List<ConsumerRecord<String, String>> confirmed = published(orderId, "OrderConfirmed", 1);
        assertThat((String) JsonPath.read(confirmed.get(0).value(), "$.payload.storeCity")).isEqualTo("Izmir");
        assertThat((List<?>) JsonPath.read(confirmed.get(0).value(), "$.payload.items")).hasSize(1);
        assertThat((String) JsonPath.read(confirmed.get(0).value(), "$.payload.warehouseId"))
                .isEqualTo(warehouseId.toString());

        // sevkiyat planlanmadan hazirlik baslatilamaz
        mvc.perform(post("/api/v1/orders/{id}/prepare", orderId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("shipment is still being planned")));

        // 3) Shipment planlandi -> saga FULFILLMENT, siparis sevkiyat kimligini tutar
        UUID shipmentId = shipmentCreated(orderId);
        awaitSagaStep(orderId, "FULFILLMENT");
        assertThat(saga(orderId)).containsEntry("status", "RUNNING").containsEntry("deadline_at", null);
        mvc.perform(get("/api/v1/orders/{id}", orderId)).andExpect(jsonPath("$.shipmentId").value(shipmentId.toString()))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        // 4) depo operatoru adimlari; hazir olunca OrderReadyForShipment yayinlanir
        mvc.perform(post("/api/v1/orders/{id}/prepare", orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREPARING"));
        mvc.perform(post("/api/v1/orders/{id}/ready", orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_SHIPMENT"));
        List<ConsumerRecord<String, String>> ready = published(orderId, "OrderReadyForShipment", 1);
        assertThat((String) JsonPath.read(ready.get(0).value(), "$.payload.shipmentId")).isEqualTo(shipmentId.toString());

        // sevkiyat basladiktan sonra iptal edilemez
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("READY_FOR_SHIPMENT")));

        // 5) sevk -> teslim
        shipmentDispatched(orderId, shipmentId);
        awaitStatus(orderId, "SHIPPED");
        shipmentDelivered(orderId, shipmentId);
        awaitStatus(orderId, "DELIVERED");

        assertThat(saga(orderId)).containsEntry("step", "FULFILLMENT").containsEntry("status", "COMPLETED")
                .containsEntry("deadline_at", null);
        assertThat(publishedTypes(orderId, 6)).containsExactly("OrderCreated", "OrderConfirmed",
                "OrderReadyForShipment", "OrderShipped", "OrderDelivered");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CONFIRMED", "PREPARING",
                "READY_FOR_SHIPMENT", "SHIPPED", "DELIVERED");
        assertHistoryIsAContinuousChain(orderId);
        mvc.perform(get("/api/v1/orders/{id}/status", orderId)).andExpect(jsonPath("$.terminal").value(true))
                .andExpect(jsonPath("$.saga.status").value("COMPLETED"));
    }

    @Test
    void insufficientStockFailsTheOrderWithoutCompensation() throws Exception {
        UUID orderId = createOrder();

        reservationFailed(orderId);
        awaitStatus(orderId, "FAILED");

        mvc.perform(get("/api/v1/orders/{id}/status", orderId))
                .andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.terminal").value(true))
                .andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.saga.status").value("FAILED"))
                .andExpect(jsonPath("$.history[2].reason").value(org.hamcrest.Matchers.containsString("requested 10")));
        // telafi edilecek rezervasyon yok: OrderCancellationRequested yayinlanmaz
        List<String> types = publishedTypes(orderId, 2);
        assertThat(types).containsExactly("OrderCreated", "OrderFailed");
        List<ConsumerRecord<String, String>> failed = published(orderId, "OrderFailed", 1);
        assertThat((String) JsonPath.read(failed.get(0).value(), "$.payload.reason")).isEqualTo("INSUFFICIENT_STOCK");

        // gec gelen rezervasyon FAILED siparisi degistirmez; iptal de reddedilir
        UUID late = reserved(orderId);
        awaitProcessed(late);
        assertThat(statusOf(orderId)).isEqualTo("FAILED");
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isConflict());
        assertHistoryIsAContinuousChain(orderId);
    }

    // ------------------------------------------------------------------ sevkiyat adimi: basarisizlik ve telafi

    @Test
    void shipmentCreationFailureCompensatesAndEndsFailedNotCancelled() throws Exception {
        UUID orderId = createOrder();
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");

        shipmentCreationFailed(orderId);
        awaitStatus(orderId, "CANCELLATION_PENDING");

        // telafi talebi: Inventory stoku serbest birakmali ve Shipment (varsa) sevkiyati iptal etmeli
        List<ConsumerRecord<String, String>> requested = published(orderId, "OrderCancellationRequested", 1);
        assertThat((String) JsonPath.read(requested.get(0).value(), "$.payload.reason"))
                .isEqualTo("SHIPMENT_CREATION_FAILED");
        assertThat((String) JsonPath.read(requested.get(0).value(), "$.payload.requestedBy")).isEqualTo("saga");
        mvc.perform(get("/api/v1/orders/{id}/status", orderId)).andExpect(jsonPath("$.saga.status").value("COMPENSATING"))
                .andExpect(jsonPath("$.failureReason").value("SHIPMENT_CREATION_FAILED"));

        // Inventory onayladi -> FAILED (kullanici iptali olmadigi icin CANCELLED degil)
        released(orderId);
        awaitStatus(orderId, "FAILED");
        assertThat(saga(orderId)).containsEntry("status", "FAILED");
        assertThat(publishedTypes(orderId, 4)).containsExactly("OrderCreated", "OrderConfirmed",
                "OrderCancellationRequested", "OrderFailed");
        List<ConsumerRecord<String, String>> failed = published(orderId, "OrderFailed", 1);
        assertThat((String) JsonPath.read(failed.get(0).value(), "$.payload.reason")).isEqualTo("SHIPMENT_CREATION_FAILED");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CONFIRMED",
                "CANCELLATION_PENDING", "FAILED");
        assertHistoryIsAContinuousChain(orderId);
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isConflict());
    }

    @Test
    void userCancelDuringFailureCompensationIsHarmlessAndTheOrderStillFails() throws Exception {
        UUID orderId = createOrder();
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");
        shipmentCreationFailed(orderId);
        awaitStatus(orderId, "CANCELLATION_PENDING");

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted());
        released(orderId);

        awaitStatus(orderId, "FAILED");
        assertThat(publishedTypes(orderId, 4).stream().filter("OrderCancellationRequested"::equals).count())
                .as("one compensation request only").isEqualTo(1);
    }

    @Test
    void shipmentEventsInTheWrongStateAreIgnored() throws Exception {
        // sevkiyat planlandi bilgisi, kullanici iptalinden sonra gelirse yok sayilir (Shipment, iptal event'iyle kendi tarafini toparlar)
        UUID cancelled = createOrder();
        reserved(cancelled);
        awaitStatus(cancelled, "CONFIRMED");
        mvc.perform(post("/api/v1/orders/{id}/cancel", cancelled)).andExpect(status().isAccepted());
        shipmentCreated(cancelled);
        shipmentCreationFailed(cancelled);
        UUID marker = reply(cancelled, "InventoryReserved", new com.smartlogistics.events.InventoryEvents
                .InventoryReserved(cancelled, warehouseId, List.of()));
        awaitProcessed(marker);
        assertThat(statusOf(cancelled)).isEqualTo("CANCELLATION_PENDING");
        assertThat(jdbc.sql("SELECT shipment_id IS NULL FROM orders WHERE id = :id").param("id", cancelled)
                .query(Boolean.class).single()).as("a late shipment must not be attached").isTrue();

        // sevk/teslim, siparis READY_FOR_SHIPMENT/SHIPPED degilken yok sayilir
        UUID confirmed = createOrder();
        UUID shipmentId = confirmedWithShipment(confirmed);
        shipmentDispatched(confirmed, shipmentId);
        shipmentDelivered(confirmed, shipmentId);
        released(confirmed);
        // ayni siparise ikinci ShipmentCreated (tekrar/yeniden duyuru) de zararsiz
        shipmentCreated(confirmed, UUID.randomUUID());
        UUID sentinel = released(confirmed);
        awaitProcessed(sentinel);
        assertThat(statusOf(confirmed)).isEqualTo("CONFIRMED");
        assertThat(jdbc.sql("SELECT shipment_id FROM orders WHERE id = :id").param("id", confirmed)
                .query(UUID.class).single()).as("the first shipment stays attached").isEqualTo(shipmentId);
    }

    @Test
    void cancelWhileShipmentIsStillBeingPlannedCompensatesNormally() throws Exception {
        UUID orderId = createOrder();
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted());
        released(orderId);

        awaitStatus(orderId, "CANCELLED");
        assertThat(publishedTypes(orderId, 4)).containsExactly("OrderCreated", "OrderConfirmed",
                "OrderCancellationRequested", "OrderCancelled");
    }

    @Test
    void cancellingWhileReservingCompensatesAndEndsCancelled() throws Exception {
        UUID orderId = createOrder();

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"duplicate order\"}")).andExpect(status().isAccepted());
        assertThat(statusOf(orderId)).isEqualTo("CANCELLATION_PENDING");

        // compensation talebi yayinlanir
        List<ConsumerRecord<String, String>> requested = published(orderId, "OrderCancellationRequested", 1);
        assertThat(requested).hasSize(1);
        assertThat((String) JsonPath.read(requested.get(0).value(), "$.payload.reason")).isEqualTo("duplicate order");

        // iptal sirasinda rezervasyon tamamlandi: yok sayilir (serbest birakma zaten istendi)
        UUID late = reserved(orderId);
        awaitProcessed(late);
        assertThat(statusOf(orderId)).isEqualTo("CANCELLATION_PENDING");

        // Inventory serbest biraktigini onayladi -> CANCELLED
        released(orderId);
        awaitStatus(orderId, "CANCELLED");
        assertThat(saga(orderId)).containsEntry("status", "CANCELLED").containsEntry("deadline_at", null);
        assertThat(publishedTypes(orderId, 3)).containsExactly("OrderCreated", "OrderCancellationRequested",
                "OrderCancelled");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CANCELLATION_PENDING",
                "CANCELLED");
        assertHistoryIsAContinuousChain(orderId);

        // iptal edilmis siparisi tekrar iptal: idempotent, yeni event yok
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(publishedTypes(orderId, 3)).hasSize(3);
    }

    @Test
    void cancellingAConfirmedOrderReleasesItsStock() throws Exception {
        UUID orderId = createOrder();
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("CANCELLATION_PENDING"));
        released(orderId);
        awaitStatus(orderId, "CANCELLED");

        assertThat(publishedTypes(orderId, 4)).containsExactly("OrderCreated", "OrderConfirmed",
                "OrderCancellationRequested", "OrderCancelled");
        assertHistoryIsAContinuousChain(orderId);
    }

    @Test
    void cancellingAnOrderBeingPreparedAlsoCompensates() throws Exception {
        UUID orderId = createOrder();
        confirmedWithShipment(orderId);
        mvc.perform(post("/api/v1/orders/{id}/prepare", orderId)).andExpect(status().isOk());

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted());
        released(orderId);
        awaitStatus(orderId, "CANCELLED");

        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CONFIRMED", "PREPARING",
                "CANCELLATION_PENDING", "CANCELLED");
    }

    @Test
    void emptyReleaseAcknowledgementCompletesACancellationThatNeverReserved() throws Exception {
        UUID orderId = createOrder();
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted());

        // Rezervasyon is kurali nedeniyle basarisiz oldu (iptal beklerken): yok sayilir ...
        UUID failed = reservationFailed(orderId);
        awaitProcessed(failed);
        assertThat(statusOf(orderId)).isEqualTo("CANCELLATION_PENDING");
        // ... Inventory'nin bos serbest birakma onayi iptali tamamlar (warehouseId null, items bos).
        releasedNothing(orderId);

        awaitStatus(orderId, "CANCELLED");
        assertHistoryIsAContinuousChain(orderId);
    }

    @Test
    void duplicateOutOfOrderAndUnexpectedEventsAreHarmless() throws Exception {
        UUID orderId = createOrder();
        UUID eventId = UUID.randomUUID();
        UUID wh = warehouseId;

        // ayni eventId iki kez teslim edildi (at-least-once)
        replyWithId(eventId, orderId, "InventoryReserved", new com.smartlogistics.events.InventoryEvents
                .InventoryReserved(orderId, wh, List.of()));
        replyWithId(eventId, orderId, "InventoryReserved", new com.smartlogistics.events.InventoryEvents
                .InventoryReserved(orderId, wh, List.of()));
        awaitStatus(orderId, "CONFIRMED");
        // farkli eventId ile ikinci InventoryReserved ve istenmemis bir InventoryReleased: durum bazli yok sayilir
        UUID again = reserved(orderId);
        UUID stray = released(orderId);
        awaitProcessed(again);
        awaitProcessed(stray);

        assertThat(statusOf(orderId)).isEqualTo("CONFIRMED");
        assertThat(publishedTypes(orderId, 2)).containsExactly("OrderCreated", "OrderConfirmed");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CONFIRMED");
    }

    @Test
    void eventsForUnknownOrdersAreIgnoredWithoutDeadLettering() {
        UUID unknownOrder = UUID.randomUUID();

        UUID e1 = reserved(unknownOrder);
        UUID e2 = reservationFailed(unknownOrder);
        UUID e3 = released(unknownOrder);
        awaitProcessed(e1);
        awaitProcessed(e2);
        awaitProcessed(e3);

        assertThat(dltCount(unknownOrder)).isZero();
        assertThat(statusOf(unknownOrder)).isNull();
    }

    @Test
    void concurrentCancelAndReservationResultNeverLoseAnUpdate() throws Exception {
        int orders = 8;
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < orders; i++) {
            ids.add(createOrder());
        }

        ExecutorService pool = Executors.newFixedThreadPool(orders * 2);
        List<Future<?>> futures = new ArrayList<>();
        for (UUID id : ids) {
            // iptal ile InventoryReserved ayni anda gelir; iptal istemcisi catismada yeniden dener
            futures.add(pool.submit(() -> {
                for (int attempt = 0; attempt < 20; attempt++) {
                    int code = mvc.perform(post("/api/v1/orders/{id}/cancel", id)).andReturn().getResponse().getStatus();
                    if (code == 202) {
                        return null;
                    }
                    Thread.sleep(25);
                }
                throw new AssertionError("cancel never succeeded for " + id);
            }));
            futures.add(pool.submit(() -> reserved(id)));
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        for (UUID id : ids) {
            // hangisi once islenirse islensin sonuc ayni: iptal asla kaybolmaz
            awaitStatus(id, "CANCELLATION_PENDING");
            assertHistoryIsAContinuousChain(id);
            assertThat(publishedTypes(id, 2).stream().filter("OrderCancellationRequested"::equals).count()).isEqualTo(1);
            released(id);
        }
        for (UUID id : ids) {
            awaitStatus(id, "CANCELLED");
            assertHistoryIsAContinuousChain(id);
        }
    }
}

package com.smartlogistics.order.infrastructure;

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
    void successfulFlowConfirmsTheOrderAndAllowsOperatorSteps() throws Exception {
        UUID orderId = createOrder();

        // 1) OrderCreated Kafka'ya cikar (Inventory bunu tuketecek)
        List<ConsumerRecord<String, String>> created = published(orderId, "OrderCreated", 1);
        assertThat(created).hasSize(1);
        assertThat((String) JsonPath.read(created.get(0).value(), "$.payload.orderId")).isEqualTo(orderId.toString());
        assertThat(KafkaTestSupport.header(created.get(0), "eventType")).isEqualTo("OrderCreated");

        // 2) Inventory rezerve etti -> CONFIRMED
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");
        assertThat(saga(orderId)).containsEntry("step", "FULFILLMENT").containsEntry("status", "RUNNING")
                .containsEntry("deadline_at", null);
        assertThat(publishedTypes(orderId, 2)).containsExactly("OrderCreated", "OrderConfirmed");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CONFIRMED");

        // 3) depo operatoru adimlari
        mvc.perform(post("/api/v1/orders/{id}/prepare", orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREPARING"));
        mvc.perform(post("/api/v1/orders/{id}/ready", orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_SHIPMENT"));
        assertHistoryIsAContinuousChain(orderId);

        // 4) sevkiyat basladiktan sonra iptal edilemez
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("READY_FOR_SHIPMENT")));
        assertThat(statusOf(orderId)).isEqualTo("READY_FOR_SHIPMENT");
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
        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");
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

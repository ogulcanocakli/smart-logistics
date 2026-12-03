package com.smartlogistics.order.infrastructure;

import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Takilan saga'lar: cevap gelmeyen rezervasyon ve onaylanmayan compensation zaman asimiyla kurtarilir. */
@SpringBootTest(properties = {
        "order.saga.reservation-timeout=2s",
        "order.saga.cancellation-timeout=5s",
        "order.saga.timeout-check-interval=200ms",
        "messaging.outbox.relay.poll-interval=100ms",
        "messaging.outbox.min-backoff=200ms",
        "messaging.outbox.max-backoff=1s",
        "spring.kafka.consumer.group-id=order-saga-timeout-test"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OrderSagaTimeoutIntegrationTest extends SagaTestBase {

    @BeforeEach
    void warmUp() {
        warmUpConsumer();
    }

    @Test
    void unansweredReservationStartsCompensationAndUnconfirmedCompensationFailsTheOrder() throws Exception {
        UUID orderId = createOrder();

        // 1) Inventory hic cevap vermedi -> rezervasyon zaman asimi -> compensation talebi
        awaitStatus(orderId, "CANCELLATION_PENDING");
        mvc.perform(get("/api/v1/orders/{id}/status", orderId))
                .andExpect(jsonPath("$.cancellationReason").value("RESERVATION_TIMEOUT"))
                .andExpect(jsonPath("$.saga.step").value("COMPENSATION"))
                .andExpect(jsonPath("$.saga.status").value("COMPENSATING"))
                .andExpect(jsonPath("$.history[2].actor").value("system:saga-timeout"));
        List<ConsumerRecord<String, String>> requested = published(orderId, "OrderCancellationRequested", 1);
        assertThat(requested).hasSize(1);
        assertThat((String) JsonPath.read(requested.get(0).value(), "$.payload.reason")).isEqualTo("RESERVATION_TIMEOUT");
        assertThat((String) JsonPath.read(requested.get(0).value(), "$.payload.requestedBy"))
                .isEqualTo("system:saga-timeout");

        // 2) compensation onayi da gelmedi -> FAILED (manuel mudahale)
        awaitStatus(orderId, "FAILED");
        mvc.perform(get("/api/v1/orders/{id}/status", orderId))
                .andExpect(jsonPath("$.failureReason").value("COMPENSATION_TIMEOUT"))
                .andExpect(jsonPath("$.saga.status").value("FAILED"));
        List<ConsumerRecord<String, String>> failed = published(orderId, "OrderFailed", 1);
        assertThat((String) JsonPath.read(failed.get(0).value(), "$.payload.reason")).isEqualTo("COMPENSATION_TIMEOUT");
        assertThat(historyTargets(orderId)).containsExactly("PENDING", "RESERVING_STOCK", "CANCELLATION_PENDING",
                "FAILED");
        assertHistoryIsAContinuousChain(orderId);

        // FAILED terminaldir: gec gelen onay veya iptal artik hicbir sey degistirmez
        UUID late = released(orderId);
        awaitProcessed(late);
        assertThat(statusOf(orderId)).isEqualTo("FAILED");
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isConflict());
    }

    @Test
    void releaseAcknowledgementAfterATimeoutCompletesTheCancellation() throws Exception {
        UUID orderId = createOrder();

        awaitStatus(orderId, "CANCELLATION_PENDING");
        released(orderId); // compensation suresi (5 sn) dolmadan onay geldi
        awaitStatus(orderId, "CANCELLED");

        mvc.perform(get("/api/v1/orders/{id}/status", orderId))
                .andExpect(jsonPath("$.cancellationReason").value("RESERVATION_TIMEOUT"))
                .andExpect(jsonPath("$.saga.status").value("CANCELLED"));
        assertThat(publishedTypes(orderId, 3)).containsExactly("OrderCreated", "OrderCancellationRequested",
                "OrderCancelled");
        // artik zaman asimi olmamali
        await().during(Duration.ofSeconds(6)).atMost(Duration.ofSeconds(8))
                .untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo("CANCELLED"));
    }

    @Test
    void answeredReservationNeverTimesOut() throws Exception {
        UUID orderId = createOrder();

        reserved(orderId);
        awaitStatus(orderId, "CONFIRMED");

        // reservation-timeout (2 sn) ve ustu gecse de FULFILLMENT adiminda zaman asimi yoktur
        await().during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(6))
                .untilAsserted(() -> assertThat(statusOf(orderId)).isEqualTo("CONFIRMED"));
        assertThat(publishedTypes(orderId, 2)).containsExactly("OrderCreated", "OrderConfirmed");
    }
}

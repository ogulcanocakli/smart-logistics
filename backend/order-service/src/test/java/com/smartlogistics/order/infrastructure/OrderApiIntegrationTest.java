package com.smartlogistics.order.infrastructure;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class OrderApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired com.smartlogistics.order.domain.repository.OrderRepository orderRepository;
    @Autowired com.smartlogistics.order.domain.repository.SagaRepository sagaRepository;

    private final UUID warehouseId = UUID.randomUUID();
    private final UUID productA = UUID.randomUUID();
    private final UUID productB = UUID.randomUUID();

    private String createStore() throws Exception {
        String code = "ST-" + UUID.randomUUID().toString().substring(0, 8);
        String body = mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"Kadikoy Magaza\",\"city\":\"Istanbul\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String orderJson(String storeId, String items) {
        return "{\"storeId\":\"" + storeId + "\",\"warehouseId\":\"" + warehouseId + "\",\"items\":" + items + "}";
    }

    private String defaultItems() {
        return "[{\"productId\":\"" + productA + "\",\"quantity\":10,\"unit\":\"PIECE\"},"
                + "{\"productId\":\"" + productB + "\",\"quantity\":2.5,\"unit\":\"KG\"}]";
    }

    private ResultActions postOrder(String storeId, String items, String idempotencyKey) throws Exception {
        var request = post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(orderJson(storeId, items));
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request);
    }

    private String createOrder(String storeId) throws Exception {
        String body = postOrder(storeId, defaultItems(), null).andExpect(status().isAccepted()).andReturn()
                .getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private static String bodyOf(MvcResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Map<String, Object>> outbox(String orderId) {
        return jdbc.sql("SELECT event_type, topic, CAST(payload AS text) AS payload FROM outbox_events "
                + "WHERE aggregate_id = :id ORDER BY seq").param("id", orderId).query().listOfRows();
    }

    // ------------------------------------------------------------------ olusturma

    @Test
    void createReturnsAcceptedAndStartsTheSaga() throws Exception {
        String storeId = createStore();

        MvcResult result = postOrder(storeId, defaultItems(), null)
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", org.hamcrest.Matchers.containsString("/api/v1/orders/")))
                .andExpect(jsonPath("$.status").value("RESERVING_STOCK"))
                .andExpect(jsonPath("$.orderNumber", matchesPattern("ORD-\\d{8}-\\d{6}")))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andReturn();
        String orderId = JsonPath.read(result.getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/v1/orders/{id}/status", orderId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESERVING_STOCK"))
                .andExpect(jsonPath("$.terminal").value(false))
                .andExpect(jsonPath("$.saga.step").value("STOCK_RESERVATION"))
                .andExpect(jsonPath("$.saga.status").value("RUNNING"))
                .andExpect(jsonPath("$.saga.deadlineAt").isNotEmpty())
                .andExpect(jsonPath("$.history", hasSize(2)))
                .andExpect(jsonPath("$.history[0].to").value("PENDING"))
                .andExpect(jsonPath("$.history[0].actor").value("admin@test.local"))
                .andExpect(jsonPath("$.history[1].from").value("PENDING"))
                .andExpect(jsonPath("$.history[1].to").value("RESERVING_STOCK"))
                .andExpect(jsonPath("$.history[1].actor").value("saga"));

        List<Map<String, Object>> events = outbox(orderId);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).get("event_type")).isEqualTo("OrderCreated");
        assertThat(events.get(0).get("topic")).isEqualTo("order.events");
        String payload = (String) events.get(0).get("payload");
        assertThat((String) JsonPath.read(payload, "$.payload.warehouseId")).isEqualTo(warehouseId.toString());
        assertThat((List<?>) JsonPath.read(payload, "$.payload.items")).hasSize(2);
        assertThat((String) JsonPath.read(payload, "$.aggregateId")).isEqualTo(orderId);
    }

    @Test
    void orderNumbersAreSequentialAndUnique() throws Exception {
        String storeId = createStore();
        String first = JsonPath.read(postOrder(storeId, defaultItems(), null).andReturn().getResponse()
                .getContentAsString(), "$.orderNumber");
        String second = JsonPath.read(postOrder(storeId, defaultItems(), null).andReturn().getResponse()
                .getContentAsString(), "$.orderNumber");

        assertThat(first).isNotEqualTo(second);
        assertThat(Long.parseLong(second.substring(second.lastIndexOf('-') + 1)))
                .isEqualTo(Long.parseLong(first.substring(first.lastIndexOf('-') + 1)) + 1);
    }

    @Test
    void unknownStoreIsNotFoundAndNothingIsWritten() throws Exception {
        long before = jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single();

        postOrder(UUID.randomUUID().toString(), defaultItems(), null).andExpect(status().isNotFound());

        assertThat(jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single()).isEqualTo(before);
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        String storeId = createStore();
        postOrder(storeId, "[]", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").isNotEmpty());
        postOrder(storeId, "[{\"productId\":\"" + productA + "\",\"quantity\":0,\"unit\":\"PIECE\"}]", null)
                .andExpect(status().isBadRequest());
        postOrder(storeId, "[{\"productId\":\"" + productA + "\",\"quantity\":-3,\"unit\":\"PIECE\"}]", null)
                .andExpect(status().isBadRequest());
        postOrder(storeId, "[{\"productId\":\"" + productA + "\",\"quantity\":1.2345,\"unit\":\"PIECE\"}]", null)
                .andExpect(status().isBadRequest());
        postOrder(storeId, "[{\"productId\":\"" + productA + "\",\"quantity\":1,\"unit\":\"\"}]", null)
                .andExpect(status().isBadRequest());
        postOrder(storeId, "[{\"quantity\":1,\"unit\":\"PIECE\"}]", null).andExpect(status().isBadRequest());
        // ayni urun iki kez
        postOrder(storeId, "[{\"productId\":\"" + productA + "\",\"quantity\":1,\"unit\":\"PIECE\"},"
                + "{\"productId\":\"" + productA + "\",\"quantity\":2,\"unit\":\"PIECE\"}]", null)
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void idempotencyKeyReplaysTheSameOrderWithoutANewSaga() throws Exception {
        String storeId = createStore();
        String key = "order-" + UUID.randomUUID();

        String firstBody = postOrder(storeId, defaultItems(), key).andExpect(status().isAccepted()).andReturn()
                .getResponse().getContentAsString();
        String orderId = JsonPath.read(firstBody, "$.id");
        postOrder(storeId, defaultItems(), key).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(orderId));

        assertThat(outbox(orderId)).as("a replay must not start a second saga").hasSize(1);
        assertThat(jdbc.sql("SELECT count(*) FROM orders WHERE idempotency_key = :k").param("k", key)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentContentIsAConflictAndItemOrderDoesNotMatter() throws Exception {
        String storeId = createStore();
        String key = "order-" + UUID.randomUUID();
        postOrder(storeId, defaultItems(), key).andExpect(status().isAccepted());

        String reordered = "[{\"productId\":\"" + productB + "\",\"quantity\":2.500,\"unit\":\"KG\"},"
                + "{\"productId\":\"" + productA + "\",\"quantity\":10.0,\"unit\":\"PIECE\"}]";
        postOrder(storeId, reordered, key).andExpect(status().isOk());

        String different = "[{\"productId\":\"" + productA + "\",\"quantity\":11,\"unit\":\"PIECE\"}]";
        postOrder(storeId, different, key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"));
        postOrder(storeId, defaultItems(), "x".repeat(129)).andExpect(status().isBadRequest());
    }

    @Test
    void sameKeySubmittedConcurrentlyCreatesExactlyOneOrder() throws Exception {
        String storeId = createStore();
        String key = "order-" + UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> postOrder(storeId, defaultItems(), key).andReturn());
        }
        List<MvcResult> results = new ArrayList<>();
        for (Future<MvcResult> f : pool.invokeAll(tasks)) {
            results.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isIn(200, 202));
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 202).count()).isEqualTo(1);
        assertThat(results.stream().map(r -> (String) JsonPath.read(bodyOf(r), "$.id")).distinct().count())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM orders WHERE idempotency_key = :k").param("k", key)
                .query(Long.class).single()).isEqualTo(1);
        String orderId = JsonPath.read(results.get(0).getResponse().getContentAsString(), "$.id");
        assertThat(outbox(orderId)).hasSize(1);
    }

    // ------------------------------------------------------------------ sorgulama

    @Test
    void listFiltersByStatusAndStoreAndPaginates() throws Exception {
        String storeA = createStore();
        String storeB = createStore();
        for (int i = 0; i < 3; i++) {
            createOrder(storeA);
        }
        createOrder(storeB);

        mvc.perform(get("/api/v1/orders").param("storeId", storeA).param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].items").isNotEmpty());
        mvc.perform(get("/api/v1/orders").param("storeId", storeB).param("status", "RESERVING_STOCK"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/orders").param("storeId", storeB).param("status", "CONFIRMED"))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/orders")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders").param("status", "BOGUS")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/orders").param("size", "0")).andExpect(status().isBadRequest());
    }

    @Test
    void getAndStatusOfUnknownOrderAreNotFound() throws Exception {
        mvc.perform(get("/api/v1/orders/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/orders/{id}/status", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/orders/{id}/cancel", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/orders/not-a-uuid")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ iptal ve gecis kurallari

    @Test
    void cancellingWhileReservingStartsCompensationExactlyOnce() throws Exception {
        String orderId = createOrder(createStore());

        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"customer changed mind\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("CANCELLATION_PENDING"))
                .andExpect(jsonPath("$.cancellationReason").value("customer changed mind"));
        // tekrar iptal: idempotent
        mvc.perform(post("/api/v1/orders/{id}/cancel", orderId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("CANCELLATION_PENDING"));

        assertThat(outbox(orderId)).extracting(r -> r.get("event_type"))
                .containsExactly("OrderCreated", "OrderCancellationRequested");
        String payload = (String) outbox(orderId).get(1).get("payload");
        assertThat((String) JsonPath.read(payload, "$.payload.requestedBy")).isEqualTo("admin@test.local");
        assertThat((String) JsonPath.read(payload, "$.payload.reason")).isEqualTo("customer changed mind");

        mvc.perform(get("/api/v1/orders/{id}/status", orderId))
                .andExpect(jsonPath("$.saga.step").value("COMPENSATION"))
                .andExpect(jsonPath("$.saga.status").value("COMPENSATING"))
                .andExpect(jsonPath("$.history", hasSize(3)));
    }

    @Test
    void operatorStepsAreRejectedBeforeTheOrderIsConfirmed() throws Exception {
        String orderId = createOrder(createStore());

        mvc.perform(post("/api/v1/orders/{id}/prepare", orderId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("RESERVING_STOCK")));
        mvc.perform(post("/api/v1/orders/{id}/ready", orderId)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/orders/{id}", orderId)).andExpect(jsonPath("$.status").value("RESERVING_STOCK"));
    }

    // ------------------------------------------------------------------ surum kontrollu guncelleme (lost update yok)

    @Test
    void staleOrderUpdateIsRejectedInsteadOfOverwritingNewerState() throws Exception {
        UUID orderId = UUID.fromString(createOrder(createStore()));
        var first = orderRepository.findById(orderId).orElseThrow();
        var second = orderRepository.findById(orderId).orElseThrow();

        first.confirm("saga", java.time.Instant.now());
        orderRepository.update(first);
        second.requestCancellation("late writer", "api", java.time.Instant.now());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> orderRepository.update(second))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus())
                .as("the first writer's state must survive").isEqualTo(com.smartlogistics.order.domain.model.OrderStatus.CONFIRMED);
        assertThat(jdbc.sql("SELECT count(*) FROM order_status_history WHERE order_id = :id").param("id", orderId)
                .query(Long.class).single()).as("the rejected update must not leave history behind").isEqualTo(3);
    }

    @Test
    void staleSagaUpdateIsRejected() throws Exception {
        UUID orderId = UUID.fromString(createOrder(createStore()));
        var first = sagaRepository.findByOrderId(orderId).orElseThrow();
        var second = sagaRepository.findByOrderId(orderId).orElseThrow();

        first.reservationConfirmed(java.time.Instant.now().plusSeconds(60), java.time.Instant.now());
        sagaRepository.update(first);
        second.compensating(java.time.Instant.now().plusSeconds(60), java.time.Instant.now());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sagaRepository.update(second))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    // ------------------------------------------------------------------ magaza

    @Test
    void storesAreCreatedListedAndUnique() throws Exception {
        String code = "UNQ-" + UUID.randomUUID().toString().substring(0, 6);
        String body = "{\"code\":\"" + code.toLowerCase() + "\",\"name\":\"Magaza\",\"city\":\"Ankara\"}";
        String id = JsonPath.read(mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code.toUpperCase(java.util.Locale.ROOT)))
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/stores/{id}", id)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        mvc.perform(get("/api/v1/stores")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/stores/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}

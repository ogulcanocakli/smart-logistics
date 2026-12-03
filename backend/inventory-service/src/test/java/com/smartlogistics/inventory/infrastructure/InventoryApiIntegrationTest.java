package com.smartlogistics.inventory.infrastructure;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class InventoryApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;

    private final UUID warehouseId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();

    private ResultActions adjust(String type, String quantity, String reason, String idempotencyKey) throws Exception {
        String body = """
                {"warehouseId":"%s","productId":"%s","type":"%s","quantity":%s,"reason":%s}
                """.formatted(warehouseId, productId, type, quantity, reason == null ? "null" : "\"" + reason + "\"");
        var request = post("/api/v1/inventory/adjustments").contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(request);
    }

    private ResultActions reserve(UUID orderId, String quantity) throws Exception {
        return mvc.perform(post("/api/v1/inventory/reservations").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"orderId":"%s","warehouseId":"%s","items":[{"productId":"%s","quantity":%s}]}
                        """.formatted(orderId, warehouseId, productId, quantity)));
    }

    private String cacheKey() {
        return "stock:" + warehouseId + ":" + productId;
    }

    @Test
    void stockInReserveReleaseLifecycleWritesLedger() throws Exception {
        adjust("IN", "20", null, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.stock.onHandQuantity").value(20))
                .andExpect(jsonPath("$.stock.availableQuantity").value(20))
                .andExpect(jsonPath("$.movement.type").value("IN"));

        UUID orderId = UUID.randomUUID();
        String reservationId = JsonPath.read(reserve(orderId, "8").andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.reservations[0].status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString(), "$.reservations[0].id");

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.onHandQuantity").value(20))
                .andExpect(jsonPath("$.reservedQuantity").value(8))
                .andExpect(jsonPath("$.availableQuantity").value(12));

        mvc.perform(post("/api/v1/inventory/reservations/{id}/release", reservationId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        // release idempotent
        mvc.perform(post("/api/v1/inventory/reservations/{id}/release", reservationId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.availableQuantity").value(20));

        // IN + RESERVATION + RELEASE
        mvc.perform(get("/api/v1/inventory/movements").param("warehouseId", warehouseId.toString())
                        .param("productId", productId.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/v1/inventory/movements").param("referenceId", orderId.toString()))
                .andExpect(jsonPath("$.content", hasSize(2)));
    }

    @Test
    void insufficientStockReturnsConflictWithDetails() throws Exception {
        adjust("IN", "3", null, null).andExpect(status().isCreated());

        reserve(UUID.randomUUID(), "5").andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Insufficient stock"))
                .andExpect(jsonPath("$.requested").value(5))
                .andExpect(jsonPath("$.available").value(3));

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.reservedQuantity").value(0));
    }

    @Test
    void stockOutCannotConsumeReservedStock() throws Exception {
        adjust("IN", "10", null, null).andExpect(status().isCreated());
        reserve(UUID.randomUUID(), "8").andExpect(status().isCreated());

        adjust("OUT", "3", null, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.available").value(2));
        adjust("OUT", "2", null, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.stock.onHandQuantity").value(8));
    }

    @Test
    void negativeAdjustmentOnUnknownStockIsRejected() throws Exception {
        adjust("ADJUSTMENT", "-1", "count correction", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.available").value(0));
    }

    @Test
    void adjustmentWithoutReasonIsBadRequest() throws Exception {
        adjust("ADJUSTMENT", "5", null, null).andExpect(status().isBadRequest());
        adjust("RESERVATION", "5", null, null).andExpect(status().isBadRequest());
    }

    @Test
    void duplicateReservationReplaysWithoutReservingAgain() throws Exception {
        adjust("IN", "10", null, null).andExpect(status().isCreated());
        UUID orderId = UUID.randomUUID();

        reserve(orderId, "4").andExpect(status().isCreated());
        reserve(orderId, "4").andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        reserve(orderId, "6").andExpect(status().isConflict());

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.reservedQuantity").value(4));
    }

    @Test
    void idempotencyKeyReplaysAndRejectsDifferentPayload() throws Exception {
        String key = "adj-" + UUID.randomUUID();
        adjust("IN", "5", null, key).andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false));
        adjust("IN", "5", null, key).andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.stock.onHandQuantity").value(5));
        adjust("IN", "9", null, key).andExpect(status().isConflict());
        adjust("IN", "5", null, "x".repeat(129)).andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.onHandQuantity").value(5));
    }

    @Test
    void releaseByOrderIsIdempotentAndSafeWithoutReservations() throws Exception {
        adjust("IN", "10", null, null).andExpect(status().isCreated());
        UUID orderId = UUID.randomUUID();
        reserve(orderId, "6").andExpect(status().isCreated());

        mvc.perform(post("/api/v1/inventory/orders/{o}/reservations/release", orderId))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("RELEASED"));
        mvc.perform(post("/api/v1/inventory/orders/{o}/reservations/release", orderId))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("RELEASED"));
        mvc.perform(post("/api/v1/inventory/orders/{o}/reservations/release", UUID.randomUUID()))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.reservedQuantity").value(0));
    }

    @Test
    void readsAreCachedInRedisAndEvictedOnWrite() throws Exception {
        adjust("IN", "10", null, null).andExpect(status().isCreated());
        assertThat(redis.hasKey(cacheKey())).isFalse();

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId)).andExpect(status().isOk());
        assertThat(redis.hasKey(cacheKey())).isTrue();
        assertThat(redis.getExpire(cacheKey())).isPositive().isLessThanOrEqualTo(30);

        // ikinci okuma cache'ten gelir ve ayni degeri doner
        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.onHandQuantity").value(10));

        reserve(UUID.randomUUID(), "4").andExpect(status().isCreated());
        assertThat(redis.hasKey(cacheKey())).as("write must evict the cache entry").isFalse();

        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId))
                .andExpect(jsonPath("$.reservedQuantity").value(4));
    }

    @Test
    void reservationDecisionsIgnoreAStaleCache() throws Exception {
        adjust("IN", "2", null, null).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/inventory/{w}/{p}", warehouseId, productId)).andExpect(status().isOk());
        // cache'e eski/yanlis (bol) bir deger yaz: karar DB'ye gore verilmeli
        redis.opsForHash().put(cacheKey(), "onHand", "1000");

        reserve(UUID.randomUUID(), "5").andExpect(status().isConflict());
    }

    @Test
    void validationAndNotFound() throws Exception {
        mvc.perform(post("/api/v1/inventory/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":null,\"items\":[]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").isNotEmpty());
        reserve(UUID.randomUUID(), "0").andExpect(status().isBadRequest());
        reserve(UUID.randomUUID(), "-2").andExpect(status().isBadRequest());
        reserve(UUID.randomUUID(), "1.2345").andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/inventory/{w}/{p}", UUID.randomUUID(), UUID.randomUUID()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/inventory/reservations/{id}/release", UUID.randomUUID()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/inventory").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/inventory").param("warehouseId", "not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void listWithoutFiltersWorks() throws Exception {
        adjust("IN", "1", null, null).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/inventory")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isNotEmpty());
        mvc.perform(get("/api/v1/inventory").param("warehouseId", warehouseId.toString()).param("sort", "onHand,asc"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/inventory/movements")).andExpect(status().isOk());
    }
}

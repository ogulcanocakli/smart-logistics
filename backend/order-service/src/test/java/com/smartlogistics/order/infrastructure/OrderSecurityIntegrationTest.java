package com.smartlogistics.order.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class OrderSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }
    @Autowired JdbcClient jdbc;

    private final UUID warehouseId = UUID.randomUUID();

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        String id = UUID.randomUUID().toString();
        verify(mvc, List.of(
                Endpoint.get("/api/v1/orders", Permissions.ORDER_READ),
                Endpoint.get("/api/v1/orders/" + id, Permissions.ORDER_READ),
                Endpoint.get("/api/v1/orders/" + id + "/status", Permissions.ORDER_READ),
                Endpoint.post("/api/v1/orders", "{}", Permissions.ORDER_CREATE),
                Endpoint.post("/api/v1/orders/" + id + "/cancel", null, Permissions.ORDER_CANCEL),
                Endpoint.post("/api/v1/orders/" + id + "/prepare", null, Permissions.ORDER_PREPARE),
                Endpoint.post("/api/v1/orders/" + id + "/ready", null, Permissions.ORDER_PREPARE),
                Endpoint.get("/api/v1/stores", Permissions.STORE_READ),
                Endpoint.get("/api/v1/stores/" + id, Permissions.STORE_READ),
                Endpoint.post("/api/v1/stores", "{}", Permissions.STORE_WRITE)));
    }

    private String createStore() throws Exception {
        String code = "ST-" + UUID.randomUUID().toString().substring(0, 8);
        String body = mvc.perform(post("/api/v1/stores").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"Magaza\",\"city\":\"Istanbul\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions postOrder(String storeId, String bearer) throws Exception {
        return mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .content("{\"storeId\":\"" + storeId + "\",\"warehouseId\":\"" + warehouseId + "\",\"items\":[{"
                        + "\"productId\":\"" + UUID.randomUUID() + "\",\"quantity\":1,\"unit\":\"PIECE\"}]}"));
    }

    private static String operator(String storeId) {
        return TestTokens.bearer(TestTokens.forStore(UUID.fromString(storeId), Permissions.ORDER_READ,
                Permissions.ORDER_CREATE, Permissions.ORDER_CANCEL, Permissions.STORE_READ));
    }

    private String adminOrder(String storeId) throws Exception {
        String body = postOrder(storeId, TestTokens.bearer(TestTokens.admin())).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    @Test
    void aStoreOperatorCanCreateOrdersOnlyForTheirOwnStore() throws Exception {
        String storeA = createStore();
        String storeB = createStore();

        postOrder(storeA, operator(storeA)).andExpect(status().isAccepted());
        postOrder(storeB, operator(storeA)).andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT count(*) FROM orders WHERE store_id = CAST(:s AS uuid)").param("s", storeB)
                .query(Long.class).single()).isZero();
    }

    @Test
    void aStoreOperatorOnlySeesTheirOwnStoresOrdersInListings() throws Exception {
        String storeA = createStore();
        String storeB = createStore();
        String orderA = adminOrder(storeA);
        String orderB = adminOrder(storeB);

        mvc.perform(get("/api/v1/orders").param("size", "100").header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id", hasItem(orderA)))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(orderB))));
        mvc.perform(get("/api/v1/orders").param("storeId", storeB).header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders").param("size", "100").header(HttpHeaders.AUTHORIZATION,
                        TestTokens.bearer(TestTokens.admin())))
                .andExpect(jsonPath("$.content[*].id", hasItem(orderA))).andExpect(jsonPath("$.content[*].id", hasItem(orderB)));
    }

    @Test
    void anotherStoresOrderLooksNonExistentAndCannotBeCancelled() throws Exception {
        String storeA = createStore();
        String storeB = createStore();
        String orderB = adminOrder(storeB);
        String asA = operator(storeA);

        mvc.perform(get("/api/v1/orders/" + orderB).header(HttpHeaders.AUTHORIZATION, asA)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/orders/" + orderB + "/status").header(HttpHeaders.AUTHORIZATION, asA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/orders/" + orderB + "/cancel").header(HttpHeaders.AUTHORIZATION, asA))
                .andExpect(status().isNotFound());

        assertThat(jdbc.sql("SELECT status FROM orders WHERE id = CAST(:i AS uuid)").param("i", orderB)
                .query(String.class).single()).isEqualTo("RESERVING_STOCK");
        // magazanin kendi siparisi: erisim + iptal
        String orderA = adminOrder(storeA);
        mvc.perform(get("/api/v1/orders/" + orderA).header(HttpHeaders.AUTHORIZATION, asA)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/" + orderA + "/cancel").header(HttpHeaders.AUTHORIZATION, asA))
                .andExpect(status().isAccepted());
    }

    @Test
    void storesAreScopedToo() throws Exception {
        String storeA = createStore();
        String storeB = createStore();
        String asA = operator(storeA);

        mvc.perform(get("/api/v1/stores").header(HttpHeaders.AUTHORIZATION, asA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(storeA));
        mvc.perform(get("/api/v1/stores/" + storeB).header(HttpHeaders.AUTHORIZATION, asA)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/stores/" + storeA).header(HttpHeaders.AUTHORIZATION, asA)).andExpect(status().isOk());
    }

    @Test
    void aMalformedStoreClaimGrantsNoStoreAtAll() throws Exception {
        String storeA = createStore();
        String orderA = adminOrder(storeA);
        // Gecersiz kapsam talebi "kapsamsiz = her sey" anlamina gelmemeli.
        String broken = TestTokens.bearer(TestTokens.builder()
                .permissions(List.of(Permissions.ORDER_READ, Permissions.STORE_READ)).rawClaim("storeId", "not-a-uuid").build());

        mvc.perform(get("/api/v1/orders/" + orderA).header(HttpHeaders.AUTHORIZATION, broken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/stores").header(HttpHeaders.AUTHORIZATION, broken)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theAuditTrailRecordsTheRealUserNotAGenericActor() throws Exception {
        String storeA = createStore();
        String orderA = adminOrder(storeA);
        mvc.perform(post("/api/v1/orders/" + orderA + "/cancel").header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isAccepted());

        List<String> actors = jdbc.sql("SELECT actor FROM order_status_history WHERE order_id = CAST(:i AS uuid) ORDER BY seq")
                .param("i", orderA).query(String.class).list();
        assertThat(actors).contains("admin@test.local", "user@test.local").doesNotContain("api");
    }
}

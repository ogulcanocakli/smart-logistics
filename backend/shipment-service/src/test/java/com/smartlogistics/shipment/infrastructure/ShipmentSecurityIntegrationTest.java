package com.smartlogistics.shipment.infrastructure;

import org.springframework.context.ApplicationContext;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import com.smartlogistics.security.testing.TestTokens;
import com.smartlogistics.shipment.application.service.ShipmentSagaService;
import com.smartlogistics.shipment.domain.repository.ShipmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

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
class ShipmentSecurityIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }
    @Autowired JdbcClient jdbc;
    @Autowired ShipmentSagaService saga;
    @Autowired PlatformTransactionManager tm;
    @Autowired ShipmentRepository repository;

    private static final String DISPATCH = "{\"carrier\":\"Carrier A\",\"vehiclePlate\":\"34 ABC 123\","
            + "\"driverName\":\"Ali Veli\",\"packageCount\":3}";

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        String id = UUID.randomUUID().toString();
        verify(mvc, List.of(
                Endpoint.get("/api/v1/shipments", Permissions.SHIPMENT_READ),
                Endpoint.get("/api/v1/shipments/" + id, Permissions.SHIPMENT_READ),
                Endpoint.post("/api/v1/shipments/" + id + "/dispatch", "{}", Permissions.SHIPMENT_DISPATCH),
                Endpoint.post("/api/v1/shipments/" + id + "/deliver", "{}", Permissions.SHIPMENT_DELIVER),
                Endpoint.get("/api/v1/shipments/" + id + "/tracking", Permissions.SHIPMENT_READ),
                Endpoint.post("/api/v1/shipments/" + id + "/tracking", "{}", Permissions.SHIPMENT_TRACK)));
    }

    private UUID readyShipment(UUID store) {
        UUID orderId = UUID.randomUUID();
        ShipmentTestSupport.orderConfirmed(tm, saga, orderId, "4", store);
        ShipmentTestSupport.orderReady(tm, saga, orderId);
        return repository.findByOrderId(orderId).orElseThrow().getId();
    }

    private static String operator(UUID store) {
        return TestTokens.bearer(TestTokens.forStore(store, Permissions.SHIPMENT_READ, Permissions.SHIPMENT_DELIVER,
                Permissions.SHIPMENT_TRACK));
    }

    @Test
    void aStoreOperatorOnlySeesShipmentsHeadedToTheirStore() throws Exception {
        UUID storeA = UUID.randomUUID();
        UUID storeB = UUID.randomUUID();
        UUID shipmentA = readyShipment(storeA);
        UUID shipmentB = readyShipment(storeB);

        mvc.perform(get("/api/v1/shipments").param("size", "100").header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[*].id", hasItem(shipmentA.toString())))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(shipmentB.toString()))));
        mvc.perform(get("/api/v1/shipments/" + shipmentA).header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/shipments/" + shipmentB).header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/shipments/" + shipmentB + "/tracking").header(HttpHeaders.AUTHORIZATION, operator(storeA)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/shipments").param("size", "100"))
                .andExpect(jsonPath("$.content[*].id", hasItem(shipmentA.toString())))
                .andExpect(jsonPath("$.content[*].id", hasItem(shipmentB.toString())));
    }

    @Test
    void aStoreOperatorCannotDeliverAnotherStoresShipmentButCanDeliverTheirOwn() throws Exception {
        UUID storeA = UUID.randomUUID();
        UUID storeB = UUID.randomUUID();
        UUID shipmentA = readyShipment(storeA);
        UUID shipmentB = readyShipment(storeB);
        for (UUID id : List.of(shipmentA, shipmentB)) {
            mvc.perform(post("/api/v1/shipments/{id}/dispatch", id).contentType(MediaType.APPLICATION_JSON).content(DISPATCH))
                    .andExpect(status().isOk());
        }
        String deliver = "{\"receivedBy\":\"Magaza Muduru\"}";

        mvc.perform(post("/api/v1/shipments/{id}/deliver", shipmentB).contentType(MediaType.APPLICATION_JSON)
                .content(deliver).header(HttpHeaders.AUTHORIZATION, operator(storeA))).andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT status FROM shipments WHERE id = :i").param("i", shipmentB).query(String.class).single())
                .isEqualTo("DISPATCHED");

        mvc.perform(post("/api/v1/shipments/{id}/deliver", shipmentA).contentType(MediaType.APPLICATION_JSON)
                .content(deliver).header(HttpHeaders.AUTHORIZATION, operator(storeA))).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT actor FROM shipment_status_history WHERE shipment_id = :i AND to_status = 'DELIVERED'")
                .param("i", shipmentA).query(String.class).single()).isEqualTo("user@test.local");
    }

    @Test
    void aStoreOperatorCannotDispatchEvenForTheirOwnShipment() throws Exception {
        UUID storeA = UUID.randomUUID();
        UUID shipmentA = readyShipment(storeA);

        mvc.perform(post("/api/v1/shipments/{id}/dispatch", shipmentA).contentType(MediaType.APPLICATION_JSON)
                .content(DISPATCH).header(HttpHeaders.AUTHORIZATION, operator(storeA))).andExpect(status().isForbidden());
        assertThat(jdbc.sql("SELECT status FROM shipments WHERE id = :i").param("i", shipmentA).query(String.class).single())
                .isEqualTo("READY");
    }

    @Test
    void shipmentsWithoutAKnownStoreAreInvisibleToScopedUsers() throws Exception {
        UUID orphan = readyShipment(null);

        mvc.perform(get("/api/v1/shipments/" + orphan).header(HttpHeaders.AUTHORIZATION, operator(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/shipments/" + orphan)).andExpect(status().isOk());
    }
}

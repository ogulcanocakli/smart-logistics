package com.smartlogistics.warehouse.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "messaging.outbox.relay.enabled=false")
@Import(TestSecurityConfiguration.class)
@AutoConfigureMockMvc
@Testcontainers
class WarehouseApiIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    MockMvc mvc;

    private static String warehouseJson(String code, String status) {
        return """
                {"code":"%s","name":"Istanbul Dagitim Merkezi","addressLine":"Tuzla OSB","city":"Istanbul",
                 "country":"TR","status":"%s","capacityM3":12500.50}
                """.formatted(code, status);
    }

    private String createWarehouse(String code) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON)
                        .content(warehouseJson(code, "ACTIVE")))
                .andExpect(status().isCreated()).andReturn();
        return r.getResponse().getContentAsString().replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void warehouseLifecycle() throws Exception {
        String id = createWarehouse("wh-ist-" + UUID.randomUUID().toString().substring(0, 6));

        mvc.perform(get("/api/v1/warehouses/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.capacityM3").value(12500.50));

        mvc.perform(get("/api/v1/warehouses").param("q", "istanbul").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isNotEmpty());

        String code = "WH-UPD-" + UUID.randomUUID().toString().substring(0, 6);
        mvc.perform(put("/api/v1/warehouses/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content(warehouseJson(code, "MAINTENANCE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MAINTENANCE"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void locationsBelongToWarehouseAndAreUniquePerWarehouse() throws Exception {
        String id = createWarehouse("WH-LOC-" + UUID.randomUUID().toString().substring(0, 6));
        String body = "{\"code\":\"a-01\",\"zone\":\"Z1\",\"type\":\"SHELF\"}";

        mvc.perform(post("/api/v1/warehouses/" + id + "/locations").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("A-01"));

        mvc.perform(post("/api/v1/warehouses/" + id + "/locations").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/warehouses/" + id + "/locations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void duplicateCodeIsRejected() throws Exception {
        String code = "WH-DUP-" + UUID.randomUUID().toString().substring(0, 6);
        createWarehouse(code);

        mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON)
                        .content(warehouseJson(code.toLowerCase(), "ACTIVE")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Duplicate resource"));
    }

    @Test
    void invalidAndUnknownRequests() throws Exception {
        mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"\",\"capacityM3\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isNotEmpty());

        mvc.perform(get("/api/v1/warehouses/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/warehouses/" + UUID.randomUUID() + "/locations")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/warehouses").param("status", "BOGUS")).andExpect(status().isBadRequest());
    }

    @Test
    void listWithoutAnyFilterWorks() throws Exception {
        createWarehouse("WH-ALL-" + UUID.randomUUID().toString().substring(0, 6));

        mvc.perform(get("/api/v1/warehouses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isNotEmpty());
    }
}

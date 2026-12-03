package com.smartlogistics.warehouse.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.warehouse.application.port.WarehouseEventPublisher;
import com.smartlogistics.warehouse.domain.model.Warehouse;
import com.smartlogistics.warehouse.domain.repository.WarehouseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "messaging.outbox.relay.enabled=false")
@Import(TestSecurityConfiguration.class)
@AutoConfigureMockMvc
@Testcontainers
class WarehouseOutboxIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired WarehouseRepository warehouses;
    @Autowired WarehouseEventPublisher events;
    @Autowired PlatformTransactionManager txManager;

    private List<Map<String, Object>> outboxFor(String warehouseId) {
        return jdbc.sql("SELECT event_type, topic, aggregate_type, CAST(payload AS text) AS payload "
                        + "FROM outbox_events WHERE aggregate_id = :id ORDER BY seq")
                .param("id", warehouseId).query().listOfRows();
    }

    private static String json(String code, String status) {
        return "{\"code\":\"" + code + "\",\"name\":\"DC\",\"city\":\"Istanbul\",\"country\":\"TR\",\"status\":\""
                + status + "\"}";
    }

    @Test
    void createAndUpdateWriteEvents() throws Exception {
        String code = "OBX-" + UUID.randomUUID().toString().substring(0, 6);
        String body = mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON)
                        .content(json(code, "ACTIVE")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        mvc.perform(put("/api/v1/warehouses/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json(code, "MAINTENANCE"))).andExpect(status().isOk());

        List<Map<String, Object>> rows = outboxFor(id);
        assertThat(rows).extracting(r -> r.get("event_type")).containsExactly("WarehouseCreated", "WarehouseUpdated");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("topic")).isEqualTo("warehouse.events");
            assertThat(r.get("aggregate_type")).isEqualTo("Warehouse");
        });
        assertThat((String) JsonPath.read((String) rows.get(1).get("payload"), "$.payload.status"))
                .isEqualTo("MAINTENANCE");
    }

    @Test
    void duplicateCodeWritesNoEvent() throws Exception {
        String code = "DUP-" + UUID.randomUUID().toString().substring(0, 6);
        mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON).content(json(code, "ACTIVE")))
                .andExpect(status().isCreated());
        long before = jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single();

        mvc.perform(post("/api/v1/warehouses").contentType(MediaType.APPLICATION_JSON).content(json(code, "ACTIVE")))
                .andExpect(status().isConflict());

        assertThat(jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single()).isEqualTo(before);
    }

    @Test
    void rollbackRemovesBothTheWarehouseAndItsEvent() {
        Warehouse warehouse = Warehouse.create("RB-" + UUID.randomUUID().toString().substring(0, 6), "DC", null,
                "Ankara", "TR", null, null, Instant.now());

        assertThatThrownBy(() -> new TransactionTemplate(txManager).executeWithoutResult(status -> {
            events.warehouseCreated(warehouses.save(warehouse));
            throw new IllegalStateException("boom");
        })).hasMessageContaining("boom");

        assertThat(warehouses.findById(warehouse.getId())).isEmpty();
        assertThat(outboxFor(warehouse.getId().toString())).isEmpty();
    }
}

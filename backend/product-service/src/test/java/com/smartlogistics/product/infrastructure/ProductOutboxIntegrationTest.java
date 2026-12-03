package com.smartlogistics.product.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import com.jayway.jsonpath.JsonPath;
import com.smartlogistics.product.application.port.ProductEventPublisher;
import com.smartlogistics.product.domain.model.Product;
import com.smartlogistics.product.domain.model.Unit;
import com.smartlogistics.product.domain.repository.ProductRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Transactional Outbox: event, urun degisikligiyle atomik olarak outbox'a yazilir (Kafka'ya bagimlilik yok). */
@SpringBootTest(properties = "messaging.outbox.relay.enabled=false")
@Import(TestSecurityConfiguration.class)
@AutoConfigureMockMvc
@Testcontainers
class ProductOutboxIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ProductRepository products;
    @Autowired ProductEventPublisher events;
    @Autowired PlatformTransactionManager txManager;

    private List<Map<String, Object>> outboxFor(String productId) {
        return jdbc.sql("SELECT event_type, event_version, topic, aggregate_type, aggregate_id, correlation_id, "
                        + "published_at, CAST(payload AS text) AS payload FROM outbox_events "
                        + "WHERE aggregate_id = :id ORDER BY seq")
                .param("id", productId).query().listOfRows();
    }

    private String create(String sku, String correlationId) throws Exception {
        var request = post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"" + sku + "\",\"name\":\"Sut\",\"unit\":\"PIECE\"}");
        if (correlationId != null) {
            request.header("X-Correlation-Id", correlationId);
        }
        String body = mvc.perform(request).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    @Test
    void createUpdateAndDeactivateWriteOrderedEvents() throws Exception {
        String sku = "OBX-" + UUID.randomUUID().toString().substring(0, 8);
        String id = create(sku, null);

        mvc.perform(put("/api/v1/products/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"" + sku + "\",\"name\":\"Sut v2\",\"unit\":\"PIECE\",\"active\":false}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/products/" + id)).andExpect(status().isNoContent());

        List<Map<String, Object>> rows = outboxFor(id);
        // PUT(active=false): ProductUpdated + ProductDeactivated; DELETE zaten pasif oldugu icin yeni event yok.
        assertThat(rows).extracting(r -> r.get("event_type"))
                .containsExactly("ProductCreated", "ProductUpdated", "ProductDeactivated");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("topic")).isEqualTo("product.events");
            assertThat(r.get("aggregate_type")).isEqualTo("Product");
            assertThat(r.get("event_version")).isEqualTo(1);
            assertThat(r.get("published_at")).isNull();
        });
        String createdPayload = (String) rows.get(0).get("payload");
        assertThat((String) JsonPath.read(createdPayload, "$.payload.sku")).isEqualTo(sku.toUpperCase(java.util.Locale.ROOT));
        assertThat((String) JsonPath.read(createdPayload, "$.producer")).isEqualTo("product-service");
        assertThat((String) JsonPath.read(createdPayload, "$.eventId"))
                .isEqualTo(jdbc.sql("SELECT CAST(id AS text) FROM outbox_events WHERE aggregate_id = :id ORDER BY seq LIMIT 1")
                        .param("id", id).query(String.class).single());
    }

    @Test
    void correlationIdFromRequestIsCarriedIntoTheEvent() throws Exception {
        String id = create("COR-" + UUID.randomUUID().toString().substring(0, 8), "trace-abc-123");

        Map<String, Object> row = outboxFor(id).get(0);
        assertThat(row.get("correlation_id")).isEqualTo("trace-abc-123");
        assertThat((String) JsonPath.read((String) row.get("payload"), "$.correlationId")).isEqualTo("trace-abc-123");
    }

    @Test
    void requestWithoutCorrelationIdGetsOneAndEchoesIt() throws Exception {
        String sku = "GEN-" + UUID.randomUUID().toString().substring(0, 8);
        var result = mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"" + sku + "\",\"name\":\"X\",\"unit\":\"PIECE\"}"))
                .andExpect(status().isCreated()).andExpect(header().exists("X-Correlation-Id")).andReturn();
        String id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");

        assertThat(outboxFor(id).get(0).get("correlation_id"))
                .isEqualTo(result.getResponse().getHeader("X-Correlation-Id"));
    }

    @Test
    void failedRequestWritesNoEvent() throws Exception {
        String sku = "DUPE-" + UUID.randomUUID().toString().substring(0, 8);
        create(sku, null);
        long before = jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single();

        mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"" + sku + "\",\"name\":\"dup\",\"unit\":\"PIECE\"}"))
                .andExpect(status().isConflict());

        assertThat(jdbc.sql("SELECT count(*) FROM outbox_events").query(Long.class).single()).isEqualTo(before);
    }

    @Test
    void rollbackRemovesBothTheProductAndItsEvent() {
        Product product = Product.create("RB-" + UUID.randomUUID().toString().substring(0, 8), null, "Rollback",
                null, null, Unit.PIECE, true, Instant.now());
        TransactionTemplate tx = new TransactionTemplate(txManager);

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            Product saved = products.save(product);
            events.productCreated(saved);
            throw new IllegalStateException("boom after event was recorded");
        })).hasMessageContaining("boom");

        assertThat(products.findById(product.getId())).isEmpty();
        assertThat(outboxFor(product.getId().toString())).isEmpty();
    }

    @Test
    void commitKeepsBothTheProductAndItsEvent() {
        Product product = Product.create("OK-" + UUID.randomUUID().toString().substring(0, 8), null, "Commit",
                null, null, Unit.PIECE, true, Instant.now());
        TransactionTemplate tx = new TransactionTemplate(txManager);

        tx.executeWithoutResult(status -> events.productCreated(products.save(product)));

        assertThat(products.findById(product.getId())).isPresent();
        assertThat(outboxFor(product.getId().toString())).hasSize(1);
    }

    @Test
    void publishingOutsideATransactionIsRejected() {
        Product product = Product.create("NT-" + UUID.randomUUID().toString().substring(0, 8), null, "No tx",
                null, null, Unit.PIECE, true, Instant.now());

        assertThatThrownBy(() -> events.productCreated(product))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("transaction");
    }
}

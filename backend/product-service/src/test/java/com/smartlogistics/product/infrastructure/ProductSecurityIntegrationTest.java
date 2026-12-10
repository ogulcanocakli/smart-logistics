package com.smartlogistics.product.infrastructure;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.PermissionMatrix.Endpoint;
import com.smartlogistics.security.testing.RestContract;
import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static com.smartlogistics.security.testing.PermissionMatrix.verify;

@SpringBootTest(properties = "messaging.outbox.relay.enabled=false")
@AutoConfigureMockMvc
@Import(TestSecurityConfiguration.class)
@Testcontainers
class ProductSecurityIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void restAndPermissionContractIsStable() throws Exception {
        RestContract.verify(context);
    }

    @Test
    void everyEndpointEnforcesItsPermission() throws Exception {
        String id = UUID.randomUUID().toString();
        verify(mvc, List.of(
                Endpoint.get("/api/v1/products", Permissions.PRODUCT_READ),
                Endpoint.get("/api/v1/products/" + id, Permissions.PRODUCT_READ),
                Endpoint.post("/api/v1/products", "{}", Permissions.PRODUCT_WRITE),
                Endpoint.put("/api/v1/products/" + id, "{}", Permissions.PRODUCT_WRITE),
                Endpoint.delete("/api/v1/products/" + id, Permissions.PRODUCT_WRITE),
                Endpoint.get("/api/v1/categories", Permissions.PRODUCT_READ),
                Endpoint.get("/api/v1/categories/" + id, Permissions.PRODUCT_READ),
                Endpoint.post("/api/v1/categories", "{}", Permissions.PRODUCT_WRITE),
                Endpoint.put("/api/v1/categories/" + id, "{}", Permissions.PRODUCT_WRITE)));
    }
}

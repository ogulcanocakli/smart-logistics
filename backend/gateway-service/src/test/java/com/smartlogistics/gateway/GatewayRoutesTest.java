package com.smartlogistics.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class GatewayRoutesTest {

    @org.springframework.test.context.DynamicPropertySource
    static void properties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("SECURITY_JWT_PUBLIC_KEY_LOCATION", () -> "file:" + GatewayTestSupport.PUBLIC_KEY_FILE);
    }

    @Autowired
    RouteLocator routeLocator;

    @Test
    void allServiceRoutesAreConfigured() {
        List<Route> routes = routeLocator.getRoutes().collectList().block();

        assertThat(routes).extracting(Route::getId).containsExactlyInAnyOrder("product-service", "warehouse-service", "inventory-service",
                "order-service", "shipment-service", "identity-service", "identity-auth-public", "notification-service", "search-service", "reporting-service");
        assertThat(routes).filteredOn(r -> r.getId().equals("product-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8081"));
        assertThat(routes).filteredOn(r -> r.getId().equals("warehouse-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8082"));
        assertThat(routes).filteredOn(r -> r.getId().equals("inventory-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8083"));
        assertThat(routes).filteredOn(r -> r.getId().equals("order-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8084"));
        assertThat(routes).filteredOn(r -> r.getId().equals("shipment-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8085"));
        assertThat(routes).filteredOn(r -> r.getId().equals("identity-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8086"));
        assertThat(routes).filteredOn(r -> r.getId().equals("search-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8088"));
        assertThat(routes).filteredOn(r -> r.getId().equals("reporting-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8089"));
        assertThat(routes).filteredOn(r -> r.getId().equals("notification-service"))
                .singleElement().satisfies(r -> assertThat(r.getUri().toString()).isEqualTo("http://localhost:8087"));
    }
}

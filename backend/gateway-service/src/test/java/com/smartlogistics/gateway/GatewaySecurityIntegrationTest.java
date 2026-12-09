package com.smartlogistics.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.smartlogistics.gateway.GatewayTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "GATEWAY_AUTH_RATE_BURST=100000")
class GatewaySecurityIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        GatewayTestSupport.register(registry);
    }

    @LocalServerPort int port;
    WebTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void connect() throws Exception {
        client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        // her test temiz bir hiz siniri kovasiyla baslar (anahtar: istemci IP'si, hepsi 127.0.0.1)
        GatewayTestSupport.REDIS.execInContainer("redis-cli", "flushall");
    }

    @BeforeEach
    void clearBackendLog() {
        BACKEND_REQUESTS.clear();
    }

    private static final List<String> PROTECTED = List.of("/api/v1/products", "/api/v1/warehouses", "/api/v1/inventory",
            "/api/v1/orders", "/api/v1/stores", "/api/v1/shipments", "/api/v1/users", "/api/v1/roles",
            "/api/v1/notifications", "/api/v1/search/products", "/api/v1/search/admin/indices", "/api/v1/reports/dashboard",
            "/api/v1/auth/me", "/api/v1/does-not-exist");

    @Test
    void everyApiPathRequiresAuthenticationAndNeverReachesTheBackendWithoutOne() {
        for (String path : PROTECTED) {
            client.get().uri(path).exchange().expectStatus().isUnauthorized()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                    .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                    .expectBody().jsonPath("$.status").isEqualTo(401).jsonPath("$.title").isEqualTo("Unauthorized");
        }
        assertThat(BACKEND_REQUESTS).isEmpty();
    }

    @Test
    void writesWithoutATokenAreRejectedToo() {
        for (String path : List.of("/api/v1/orders", "/api/v1/products", "/api/v1/inventory/adjustments",
                "/api/v1/users", "/api/v1/auth/password")) {
            client.post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange().expectStatus()
                    .isUnauthorized();
        }
        client.delete().uri("/api/v1/products/123").exchange().expectStatus().isUnauthorized();
        assertThat(BACKEND_REQUESTS).isEmpty();
    }

    @Test
    void aValidTokenIsProxiedUnchangedToTheRightBackend() {
        String token = validToken();

        client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                .expectStatus().isOk().expectHeader().exists("X-Correlation-Id");
        client.get().uri("/api/v1/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                .expectStatus().isOk();
        client.get().uri("/api/v1/notifications/inbox").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                .expectStatus().isOk();

        assertThat(BACKEND_REQUESTS).containsExactly("GET /api/v1/orders auth=Bearer " + token,
                "GET /api/v1/users auth=Bearer " + token, "GET /api/v1/notifications/inbox auth=Bearer " + token);
    }

    @Test
    void forgedOrInvalidTokensAreAllRejectedWithTheSameGenericResponse() {
        List<String> bad = List.of(
                unsigned(),
                hs256WithPublicKeyAsSecret(),
                signed(OTHER_KEYS, ISSUER, AUDIENCE, Instant.now(), Duration.ofMinutes(15)),
                signed(KEYS, ISSUER, AUDIENCE, Instant.now().minus(Duration.ofHours(2)), Duration.ofMinutes(15)),
                signed(KEYS, "evil-issuer", AUDIENCE, Instant.now(), Duration.ofMinutes(15)),
                signed(KEYS, ISSUER, "another-api", Instant.now(), Duration.ofMinutes(15)),
                tampered(),
                "garbage", "a.b.c", "");

        for (String token : bad) {
            client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                    .expectStatus().isUnauthorized().expectBody().jsonPath("$.detail")
                    .isEqualTo("Authentication is required or the token is invalid.");
        }
        client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, "Basic YWRtaW46YWRtaW4=").exchange()
                .expectStatus().isUnauthorized();
        client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, validToken()).exchange() // sema yok
                .expectStatus().isUnauthorized();
        assertThat(BACKEND_REQUESTS).isEmpty();
    }

    @Test
    void errorResponsesNeverEchoTheTokenOrTheFailureReason() {
        String token = signed(OTHER_KEYS, ISSUER, AUDIENCE, Instant.now(), Duration.ofMinutes(15));

        String body = new String(client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange().expectStatus().isUnauthorized().expectBody().returnResult().getResponseBody());

        assertThat(body).doesNotContain(token).doesNotContainIgnoringCase("signature").doesNotContainIgnoringCase("jwt");
    }

    @Test
    void onlyLoginRefreshAndLogoutArePublicAndOnlyForPost() {
        for (String path : List.of("/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout")) {
            client.post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange().expectStatus()
                    .isOk();
        }
        assertThat(BACKEND_REQUESTS).hasSize(3).allMatch(r -> r.endsWith("auth=none"));

        // ayni yollar baska yontemlerle ve baska auth yollari acik DEGIL
        client.get().uri("/api/v1/auth/login").exchange().expectStatus().isUnauthorized();
        client.put().uri("/api/v1/auth/refresh").exchange().expectStatus().isUnauthorized();
        client.post().uri("/api/v1/auth/password").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
        client.get().uri("/api/v1/auth/me").exchange().expectStatus().isUnauthorized();
        // yol gezinme denemesi: kimliksiz erisim saglamamali (400 ile reddedilir veya 401 alir; asla 2xx degil)
        client.post().uri("/api/v1/auth/login/../users").exchange().expectStatus()
                .value(status -> assertThat(status).isIn(400, 401));
        client.post().uri("/api/v1/auth/login/extra").exchange().expectStatus().isUnauthorized();
        assertThat(BACKEND_REQUESTS).hasSize(3);
    }

    @Test
    void healthIsPublicButOtherActuatorEndpointsAreClosedToEveryone() {
        client.get().uri("/actuator/health").exchange().expectStatus().value(s -> assertThat(s).isIn(200, 503));
        client.get().uri("/actuator/health/liveness").exchange().expectStatus().isOk();
        client.get().uri("/actuator/info").exchange().expectStatus().isOk();

        for (String path : List.of("/actuator/gateway/routes", "/actuator/metrics", "/actuator/env")) {
            client.get().uri(path).exchange().expectStatus().isUnauthorized();
            client.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken()).exchange()
                    .expectStatus().isForbidden();
        }
    }

    @Test
    void corsPreflightNeedsNoCredentials() {
        client.method(HttpMethod.OPTIONS).uri("/api/v1/orders").header(HttpHeaders.ORIGIN, "http://localhost:4200")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization").exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4200");
        client.method(HttpMethod.OPTIONS).uri("/api/v1/orders").header(HttpHeaders.ORIGIN, "http://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET").exchange().expectHeader()
                .doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
        assertThat(BACKEND_REQUESTS).isEmpty();
    }
}

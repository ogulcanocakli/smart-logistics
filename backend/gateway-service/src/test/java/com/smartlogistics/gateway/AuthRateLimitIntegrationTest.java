package com.smartlogistics.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Kucuk kovayla (burst 12 / maliyet 6 = ani 2 istek) hiz siniri davranisi. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"GATEWAY_AUTH_RATE_BURST=12", "GATEWAY_AUTH_RATE_COST=6", "GATEWAY_AUTH_RATE_REPLENISH=1"})
class AuthRateLimitIntegrationTest {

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

    private int login() {
        return client.post().uri("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .returnResult(String.class).getStatus().value();
    }

    @Test
    void repeatedLoginAttemptsAreThrottledWith429AndDoNotReachTheBackend() {
        GatewayTestSupport.BACKEND_REQUESTS.clear();

        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            statuses.add(login());
        }

        assertThat(statuses.subList(0, 2)).as("the first attempts pass").containsOnly(200);
        assertThat(statuses).as("then the limiter kicks in").contains(429);
        long reached = GatewayTestSupport.BACKEND_REQUESTS.stream().filter(r -> r.contains("/auth/login")).count();
        assertThat(reached).isEqualTo(statuses.stream().filter(s -> s == 200).count());
    }

    @Test
    void throttlingAuthEndpointsDoesNotAffectNormalApiTraffic() {
        for (int i = 0; i < 6; i++) {
            login();
        }
        String token = GatewayTestSupport.validToken();

        for (int i = 0; i < 10; i++) {
            client.get().uri("/api/v1/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange()
                    .expectStatus().isOk();
        }
    }

    @Test
    void theThrottleResponseCarriesRateLimitHeaders() {
        for (int i = 0; i < 6; i++) {
            login();
        }

        client.post().uri("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isEqualTo(429).expectHeader().exists("X-RateLimit-Remaining")
                .expectHeader().exists("X-RateLimit-Burst-Capacity");
    }
}

package com.smartlogistics.search.infrastructure;

import com.smartlogistics.search.application.projection.RebuildService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Elasticsearch erisilemezken (kapali bir porta isaret eder; container gerekmez): servis ACILIR, arama uclari
 * 503 Problem Details doner, readiness etkilenmez, yeniden olusturma temiz bicimde FAILED olur.
 */
@SpringBootTest(properties = {"search.elasticsearch.uri=http://localhost:1", "spring.kafka.listener.auto-startup=false",
        "search.index.init-attempts=1", "search.index.init-delay=1ms", "search.elasticsearch.connect-timeout=500ms"})
@Import(com.smartlogistics.security.testing.TestSecurityConfiguration.class)
@AutoConfigureMockMvc
class SearchUnavailableIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired RebuildService rebuild;

    @Test
    void searchEndpointsAnswer503WithAProblemDetailAndLeakNoInternals() throws Exception {
        for (String path : new String[] {"/api/v1/search/products", "/api/v1/search/orders", "/api/v1/search/shipments"}) {
            mvc.perform(get(path).param("q", "x")).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.title").value("Search unavailable"))
                    .andExpect(jsonPath("$.detail", containsString("temporarily unavailable")))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                            .string(org.hamcrest.Matchers.not(containsString("localhost:1"))));
        }
    }

    @Test
    void theServiceStaysReadyEvenThoughElasticsearchIsDown() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
    }

    @Test
    void aRebuildAgainstAnUnreachableClusterFailsCleanlyAndCanBeRetried() {
        rebuild.start();
        RebuildService.Status first = await().atMost(30, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(200))
                .until(rebuild::status, s -> s.state() == RebuildService.State.FAILED);
        assertThat(first.error()).contains("not reachable");

        rebuild.start(); // takili kalmadi: yeniden baslatilabilir
        await().atMost(30, TimeUnit.SECONDS).pollInterval(Duration.ofMillis(200)).until(() -> {
            RebuildService.Status s = rebuild.status();
            return s.state() == RebuildService.State.FAILED && s.startedAt().isAfter(first.startedAt());
        });
    }
}

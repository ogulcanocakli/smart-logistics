package com.smartlogistics.search.infrastructure.elasticsearch;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Elasticsearch durumu (/actuator/health). Arama tamamlayici bir yetenek oldugu icin readiness grubuna DAHIL DEGILDIR:
 * Elasticsearch dusunce servis hazir kalir, arama uclari 503 doner.
 */
@Component
class ElasticsearchHealthIndicator implements HealthIndicator {

    private final ElasticsearchGateway es;

    ElasticsearchHealthIndicator(ElasticsearchGateway es) {
        this.es = es;
    }

    @Override
    public Health health() {
        try {
            JsonNode cluster = es.health();
            String status = cluster.path("status").asString("unknown");
            Health.Builder builder = "red".equals(status) ? Health.down() : Health.up();
            return builder.withDetail("clusterStatus", status).build();
        } catch (RuntimeException e) {
            return Health.down().withDetail("error", "Elasticsearch is not reachable").build();
        }
    }
}

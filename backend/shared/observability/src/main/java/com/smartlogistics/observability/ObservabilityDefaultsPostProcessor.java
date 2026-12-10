package com.smartlogistics.observability;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tum servisler icin ortak gozlemlenebilirlik varsayilanlari (ADR-018). En dusuk onceliktedir ({@code addLast}):
 * servis yml'i, ortam degiskeni veya komut satiri her zaman uzerine yazar.
 *
 * <ul>
 *   <li>Trace/metrik/log OTLP export'u varsayilan KAPALI: yerelde (IDE, test) toplayici yokken hata gurultusu olmaz.
 *       Compose/Kubernetes {@code MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED=true} ile acar; metrikler Prometheus ile cekilir.</li>
 *   <li>Kafka tuketicisi gelen {@code traceparent} basligindan izi surdurur; uretim outbox relay'dedir ve izi
 *       satirda saklanan baglamdan kendisi yazar, bu yuzden KafkaTemplate gozlemi KAPALIDIR (ADR-018).</li>
 *   <li>Yapilandirilmis log alanlari: {@code service}, {@code environment}, {@code timestamp}. Format yalnizca
 *       {@code LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash} verilince JSON olur (yerelde okunur duz metin).</li>
 * </ul>
 */
public class ObservabilityDefaultsPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SOURCE_NAME = "smartlogisticsObservabilityDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("management.tracing.export.otlp.enabled", "false");
        defaults.put("management.otlp.metrics.export.enabled", "false");
        defaults.put("management.logging.export.otlp.enabled", "false");
        defaults.put("management.metrics.distribution.percentiles-histogram.http.server.requests", "true");
        defaults.put("management.metrics.tags.application", "${spring.application.name:unknown}");
        defaults.put("management.metrics.tags.environment", "${DEPLOY_ENVIRONMENT:local}");
        defaults.put("management.opentelemetry.resource-attributes.deployment.environment.name",
                "${DEPLOY_ENVIRONMENT:local}");
        // Gurultu azaltma: outbox relay saniyede ~2 "task" span'i uretir, Spring Security her istekte ~10 filtre span'i.
        // Is akisini anlatan span'lar (HTTP, Kafka tuketici, JDBC) kalir.
        defaults.put("management.observations.enable.tasks.scheduled.execution", "false");
        defaults.put("management.observations.enable.spring.security", "false");
        defaults.put("spring.kafka.listener.observation-enabled", "true");
        defaults.put("spring.kafka.template.observation-enabled", "false");
        defaults.put("logging.structured.json.rename[@timestamp]", "timestamp");
        defaults.put("logging.structured.json.add.service", "${spring.application.name:unknown}");
        defaults.put("logging.structured.json.add.environment", "${DEPLOY_ENVIRONMENT:local}");
        environment.getPropertySources().addLast(new MapPropertySource(SOURCE_NAME, defaults));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}

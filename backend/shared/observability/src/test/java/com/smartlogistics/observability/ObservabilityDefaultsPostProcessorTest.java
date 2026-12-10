package com.smartlogistics.observability;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class ObservabilityDefaultsPostProcessorTest {

    private MockEnvironment environmentWith(String... pairs) {
        MockEnvironment env = new MockEnvironment();
        for (int i = 0; i < pairs.length; i += 2) {
            env.setProperty(pairs[i], pairs[i + 1]);
        }
        new ObservabilityDefaultsPostProcessor().postProcessEnvironment(env, null);
        return env;
    }

    @Test
    void exportersAreOffByDefaultSoLocalRunsAndTestsStayQuiet() {
        MockEnvironment env = environmentWith();

        assertThat(env.getProperty("management.tracing.export.otlp.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.otlp.metrics.export.enabled")).isEqualTo("false");
        assertThat(env.getProperty("management.logging.export.otlp.enabled")).isEqualTo("false");
        assertThat(env.getProperty("spring.kafka.listener.observation-enabled")).isEqualTo("true");
        assertThat(env.getProperty("spring.kafka.template.observation-enabled")).isEqualTo("false");
    }

    @Test
    void noisySpansAreSuppressedButBusinessSpansAreKept() {
        MockEnvironment env = environmentWith();

        assertThat(env.getProperty("management.observations.enable.tasks.scheduled.execution")).isEqualTo("false");
        assertThat(env.getProperty("management.observations.enable.spring.security")).isEqualTo("false");
        assertThat(env.getProperty("management.observations.enable.http.server.requests")).isNull();
    }

    @Test
    void explicitConfigurationAlwaysWinsOverTheDefaults() {
        MockEnvironment env = environmentWith("management.tracing.export.otlp.enabled", "true");

        assertThat(env.getProperty("management.tracing.export.otlp.enabled")).isEqualTo("true");
    }

    @Test
    void structuredLogFieldsUseTheApplicationNameAndEnvironment() {
        MockEnvironment env = environmentWith("spring.application.name", "order-service");

        assertThat(env.getProperty("logging.structured.json.add.service")).isEqualTo("order-service");
        assertThat(env.getProperty("logging.structured.json.add.environment")).isEqualTo("local");
        assertThat(env.getProperty("management.metrics.tags.application")).isEqualTo("order-service");
    }
}

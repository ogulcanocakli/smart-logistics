package com.smartlogistics.observability;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationContextTest {

    @Test
    void eventIdIsLoggedWhileAnEventIsBeingProcessedAndRestoredAfterwards() {
        try (CorrelationContext.Scope ignored = CorrelationContext.open("corr-1", "evt-1")) {
            assertThat(MDC.get("correlationId")).isEqualTo("corr-1");
            assertThat(MDC.get("causationId")).isEqualTo("evt-1");
            assertThat(MDC.get("eventId")).isEqualTo("evt-1");
        }
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("eventId")).isNull();
    }

    @Test
    void anHttpRequestScopeHasNoEventId() {
        try (CorrelationContext.Scope ignored = CorrelationContext.open("corr-2", null)) {
            assertThat(MDC.get("eventId")).isNull();
        }
    }

    @Test
    void unsafeIdsAreNeverPlacedInTheLogContext() {
        try (CorrelationContext.Scope ignored = CorrelationContext.open("bad id\nforged", "x y")) {
            assertThat(MDC.get("correlationId")).isNull();
            assertThat(MDC.get("eventId")).isNull();
        }
    }
}

package com.smartlogistics.messaging;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Outbox olayin yazildigi andaki izi saklar; relay onu Kafka'ya traceparent basligi olarak yazar (ADR-018). */
class TraceContextPropagationTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN_ID = "00f067aa0ba902b7";

    private static Tracer tracerWith(String traceId, String spanId, Boolean sampled) {
        Tracer tracer = mock(Tracer.class);
        Span span = mock(Span.class);
        TraceContext ctx = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(ctx);
        when(ctx.traceId()).thenReturn(traceId);
        when(ctx.spanId()).thenReturn(spanId);
        when(ctx.sampled()).thenReturn(sampled);
        return tracer;
    }

    @Test
    void currentSpanIsFormattedAsW3cTraceparent() {
        assertThat(TraceContexts.currentTraceparent(tracerWith(TRACE_ID, SPAN_ID, true)))
                .isEqualTo("00-" + TRACE_ID + "-" + SPAN_ID + "-01");
        assertThat(TraceContexts.currentTraceparent(tracerWith(TRACE_ID, SPAN_ID, false)))
                .isEqualTo("00-" + TRACE_ID + "-" + SPAN_ID + "-00");
    }

    @Test
    void noTracerNoSpanOrNonW3cIdsYieldNoContext() {
        assertThat(TraceContexts.currentTraceparent(null)).isNull();
        Tracer noSpan = mock(Tracer.class);
        assertThat(TraceContexts.currentTraceparent(noSpan)).isNull();
        assertThat(TraceContexts.currentTraceparent(tracerWith("abc123", SPAN_ID, true))).isNull();
    }

    @Test
    void onlyWellFormedTraceparentValuesAreAccepted() {
        assertThat(TraceContexts.isValid("00-" + TRACE_ID + "-" + SPAN_ID + "-01")).isTrue();
        assertThat(TraceContexts.isValid(null)).isFalse();
        assertThat(TraceContexts.isValid("")).isFalse();
        assertThat(TraceContexts.isValid("00-" + TRACE_ID + "-" + SPAN_ID)).isFalse();
        assertThat(TraceContexts.isValid("00-" + TRACE_ID + "-" + SPAN_ID + "-01\r\nX-Evil: 1")).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void relayWritesTheStoredTraceparentButDropsAMalformedOne() throws Exception {
        OutboxRepository repository = mock(OutboxRepository.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        MessagingProperties props = new MessagingProperties(
                new MessagingProperties.Outbox(new MessagingProperties.Outbox.Relay(true, Duration.ofMillis(500)),
                        10, Duration.ofSeconds(1), Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofDays(7)),
                new MessagingProperties.Inbox(Duration.ofDays(30)),
                new MessagingProperties.Consumer(3, Duration.ofMillis(500), 2.0, Duration.ofSeconds(5), ".DLT"),
                Duration.ofHours(1));
        String valid = "00-" + TRACE_ID + "-" + SPAN_ID + "-01";
        when(repository.claimBatch(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(
                new OutboxRow(1, UUID.randomUUID(), "a1", "t", "X", 1, "{}", "corr-1", 0, valid),
                new OutboxRow(2, UUID.randomUUID(), "a2", "t", "X", 1, "{}", "corr-2", 0, "garbage\r\nx: y"),
                new OutboxRow(3, UUID.randomUUID(), "a3", "t", "X", 1, "{}", "corr-3", 0, null)));
        OutboxRelay relay = new OutboxRelay(repository, kafka, mock(PlatformTransactionManager.class), props,
                Clock.systemUTC());

        relay.publishBatch();

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, org.mockito.Mockito.times(3)).send(sent.capture());
        assertThat(header(sent.getAllValues().get(0), "traceparent")).isEqualTo(valid);
        assertThat(header(sent.getAllValues().get(1), "traceparent")).isNull();
        assertThat(header(sent.getAllValues().get(2), "traceparent")).isNull();
        assertThat(header(sent.getAllValues().get(0), "correlationId")).isEqualTo("corr-1");
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        Header h = record.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }
}

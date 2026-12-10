package com.smartlogistics.messaging;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;

/**
 * W3C Trace Context ({@code traceparent}) yardimcisi. Outbox olayi istek span'i icinde yazar; relay ise baska bir
 * thread'de (istekten bagimsiz) Kafka'ya gonderir. Izin kopmamasi icin baglam satirda saklanir ve gonderimde
 * {@code traceparent} basligi olarak yazilir; tuketicinin Kafka gozlemi izi bu basliktan surdurur (ADR-018).
 */
final class TraceContexts {

    static final String HEADER = "traceparent";

    private TraceContexts() {
    }

    /** Gecerli span'in {@code 00-<traceId>-<spanId>-<flags>} degeri; span yoksa/tracer yoksa null. */
    static String currentTraceparent(Tracer tracer) {
        if (tracer == null) {
            return null;
        }
        Span span = tracer.currentSpan();
        if (span == null) {
            return null;
        }
        TraceContext ctx = span.context();
        String traceId = ctx.traceId();
        String spanId = ctx.spanId();
        if (traceId == null || spanId == null || traceId.length() != 32 || spanId.length() != 16) {
            return null; // 128-bit olmayan (eski) kimlikler W3C'ye cevrilmez
        }
        return "00-" + traceId + "-" + spanId + "-" + (Boolean.TRUE.equals(ctx.sampled()) ? "01" : "00");
    }

    /** Veritabanindan gelen degeri baslik olarak yazmadan once bicimini dogrular (header injection / bozuk veri). */
    static boolean isValid(String traceparent) {
        return traceparent != null && traceparent.matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
    }
}

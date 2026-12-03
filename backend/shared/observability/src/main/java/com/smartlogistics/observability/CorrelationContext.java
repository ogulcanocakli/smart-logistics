package com.smartlogistics.observability;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Correlation / causation kimliklerini MDC uzerinde tasir. HTTP filtresi ve Kafka tuketicisi bunu doldurur;
 * outbox'a yazilan event'ler buradan okur, boylece ayni is akisi tum servislerde izlenebilir.
 */
public final class CorrelationContext {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_CORRELATION_ID = "correlationId";
    public static final String MDC_CAUSATION_ID = "causationId";

    /** Log injection'i onlemek icin yalnizca guvenli formattaki degerler kabul edilir. */
    private static final Pattern SAFE = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private CorrelationContext() {
    }

    public static boolean isValid(String id) {
        return id != null && SAFE.matcher(id).matches();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    /** Mevcut correlation id'si; yoksa null. */
    public static String currentCorrelationId() {
        return MDC.get(MDC_CORRELATION_ID);
    }

    public static String currentCausationId() {
        return MDC.get(MDC_CAUSATION_ID);
    }

    /** Mevcut correlation id'si; yoksa yenisini uretir (MDC'ye yazmaz). */
    public static String currentOrNew() {
        String current = currentCorrelationId();
        return current != null ? current : newId();
    }

    /** MDC'yi gecici olarak ayarlar; close() onceki degerleri geri yukler. */
    public static Scope open(String correlationId, String causationId) {
        String previousCorrelation = MDC.get(MDC_CORRELATION_ID);
        String previousCausation = MDC.get(MDC_CAUSATION_ID);
        set(MDC_CORRELATION_ID, isValid(correlationId) ? correlationId : null);
        set(MDC_CAUSATION_ID, isValid(causationId) ? causationId : null);
        return () -> {
            set(MDC_CORRELATION_ID, previousCorrelation);
            set(MDC_CAUSATION_ID, previousCausation);
        };
    }

    private static void set(String key, String value) {
        if (value == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, value);
        }
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}

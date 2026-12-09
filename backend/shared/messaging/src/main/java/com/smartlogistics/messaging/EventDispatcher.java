package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.observability.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Kafka mesajini ayristirir, surumu dogrular, correlation context'i kurar ve handler'i inbox uzerinden calistirir.
 * <ul>
 *   <li>Handler'i olmayan eventType: yok sayilir (topic birden cok event turu tasir).</li>
 *   <li>Bilinen turun desteklenmeyen surumu / bozuk mesaj: {@link NonRetryableEventException} -> DLT.</li>
 *   <li>Handler istisnasi: yeniden firlatilir -> container retry + backoff, tukenirse DLT.</li>
 * </ul>
 */
public class EventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EventDispatcher.class);

    private final EventSerializer serializer;
    private final EventProcessing inbox;

    public EventDispatcher(EventSerializer serializer, EventProcessing inbox) {
        this.serializer = serializer;
        this.inbox = inbox;
    }

    /** @return true: handler calisti; false: event yok sayildi veya tekrardi */
    public boolean dispatch(String consumerName, String json, EventHandlers handlers) {
        EventEnvelope<JsonNode> raw = serializer.parse(json);
        if (!handlers.knows(raw.eventType())) {
            log.debug("Ignoring event type {} for consumer {}", raw.eventType(), consumerName);
            return false;
        }
        EventHandlers.Registration<?> registration = handlers.find(raw.eventType(), raw.eventVersion());
        if (registration == null) {
            throw new UnsupportedEventVersionException(raw.eventType(), raw.eventVersion());
        }
        return run(consumerName, raw, registration);
    }

    private <T> boolean run(String consumerName, EventEnvelope<JsonNode> raw, EventHandlers.Registration<T> reg) {
        EventEnvelope<T> typed = raw.withPayload(serializer.convert(raw.payload(), reg.payloadType()));
        String eventId = raw.eventId().toString();
        // Bu handler'in urettigi event'ler ayni correlationId'yi tasir; causationId bu event'in id'sidir.
        try (CorrelationContext.Scope ignored = CorrelationContext.open(raw.correlationId(), eventId)) {
            return inbox.process(consumerName, raw.eventId(), raw.eventType(), () -> reg.handler().accept(typed));
        }
    }
}

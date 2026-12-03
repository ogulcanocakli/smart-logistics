package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;

/**
 * Event sozlesmesi icin ozel JSON ayarlari. "Tolerant reader": bilinmeyen alanlar yok sayilir, boylece
 * ureticinin geriye uyumlu (alan ekleyen) degisiklikleri tuketicileri kirmaz.
 */
public class EventSerializer {

    private static final TypeReference<EventEnvelope<JsonNode>> RAW = new TypeReference<>() {
    };

    private final JsonMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    public String serialize(EventEnvelope<?> envelope) {
        try {
            return mapper.writeValueAsString(envelope);
        } catch (JacksonException e) {
            throw new IllegalStateException("Event could not be serialized: " + envelope.eventType(), e);
        }
    }

    /** Payload'i henuz ayristirmadan zarfi okur ve zorunlu alanlari dogrular. */
    public EventEnvelope<JsonNode> parse(String json) {
        EventEnvelope<JsonNode> envelope;
        try {
            envelope = mapper.readValue(json, RAW);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new InvalidEventException("Message is not a valid event envelope: " + e.getMessage(), e);
        }
        if (envelope == null || envelope.eventId() == null || envelope.eventType() == null
                || envelope.eventType().isBlank() || envelope.eventVersion() < 1
                || envelope.payload() == null || envelope.payload().isNull()) {
            throw new InvalidEventException("Event envelope is missing required fields "
                    + "(eventId, eventType, eventVersion >= 1, payload)");
        }
        return envelope;
    }

    public <T> T convert(JsonNode payload, Class<T> type) {
        try {
            return Objects.requireNonNull(mapper.treeToValue(payload, type));
        } catch (JacksonException | NullPointerException e) {
            throw new InvalidEventException("Payload does not match " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }
}

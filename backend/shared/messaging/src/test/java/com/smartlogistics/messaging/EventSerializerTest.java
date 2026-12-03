package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.EventTypes;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.ProductEvents;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventSerializerTest {

    private final EventSerializer serializer = new EventSerializer();

    private EventEnvelope<Object> envelope(Object payload) {
        return new EventEnvelope<>(UUID.randomUUID(), EventTypes.PRODUCT_CREATED, EventTypes.V1, "Product", "p-1",
                Instant.parse("2026-12-03T12:00:00Z"), "corr-1", "cause-1", "product-service", payload);
    }

    @Test
    void roundTripPreservesEnvelopeAndPayload() {
        UUID productId = UUID.randomUUID();
        var payload = new ProductEvents.ProductCreated(productId, "SKU-1", null, "Sut", null, "PIECE", true);
        EventEnvelope<Object> original = envelope(payload);

        EventEnvelope<JsonNode> raw = serializer.parse(serializer.serialize(original));
        ProductEvents.ProductCreated read = serializer.convert(raw.payload(), ProductEvents.ProductCreated.class);

        assertThat(raw.eventId()).isEqualTo(original.eventId());
        assertThat(raw.eventType()).isEqualTo("ProductCreated");
        assertThat(raw.eventVersion()).isEqualTo(1);
        assertThat(raw.occurredAt()).isEqualTo(original.occurredAt());
        assertThat(raw.correlationId()).isEqualTo("corr-1");
        assertThat(raw.causationId()).isEqualTo("cause-1");
        assertThat(read).isEqualTo(payload);
    }

    @Test
    void occurredAtIsSerializedAsIsoString() {
        String json = serializer.serialize(envelope(new ProductEvents.ProductDeactivated(UUID.randomUUID(), "S")));

        assertThat(json).contains("\"occurredAt\":\"2026-12-03T12:00:00Z\"");
    }

    @Test
    void decimalsKeepExactValueAndAreNotWrittenInScientificNotation() {
        var payload = new InventoryEvents.InventoryReserved(UUID.randomUUID(), UUID.randomUUID(),
                List.of(new InventoryEvents.Item(UUID.randomUUID(), new BigDecimal("0.000001234567890123"))));

        String json = serializer.serialize(envelope(payload));
        InventoryEvents.InventoryReserved read = serializer.convert(serializer.parse(json).payload(),
                InventoryEvents.InventoryReserved.class);

        assertThat(json).doesNotContain("E-");
        assertThat(read.items().get(0).quantity()).isEqualByComparingTo("0.000001234567890123");
    }

    @Test
    void tolerantReaderIgnoresUnknownFieldsFromNewerProducers() {
        UUID id = UUID.randomUUID();
        String json = """
                {"eventId":"%s","eventType":"ProductDeactivated","eventVersion":1,"aggregateType":"Product",
                 "aggregateId":"x","occurredAt":"2026-12-03T12:00:00Z","producer":"p","futureEnvelopeField":1,
                 "payload":{"productId":"%s","sku":"S","reasonAddedInV1Minor":"discontinued"}}
                """.formatted(id, id);

        EventEnvelope<JsonNode> raw = serializer.parse(json);
        ProductEvents.ProductDeactivated read = serializer.convert(raw.payload(), ProductEvents.ProductDeactivated.class);

        assertThat(read.sku()).isEqualTo("S");
    }

    @Test
    void missingOptionalPayloadFieldsBecomeNull() {
        String json = """
                {"eventId":"%s","eventType":"ProductCreated","eventVersion":1,"aggregateType":"Product",
                 "aggregateId":"x","occurredAt":"2026-12-03T12:00:00Z","producer":"p",
                 "payload":{"productId":"%s","sku":"S","name":"N","unit":"KG","active":true}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        ProductEvents.ProductCreated read = serializer.convert(serializer.parse(json).payload(),
                ProductEvents.ProductCreated.class);

        assertThat(read.barcode()).isNull();
        assertThat(read.categoryId()).isNull();
    }

    @Test
    void invalidJsonAndMissingFieldsAreRejectedAsNonRetryable() {
        assertThatThrownBy(() -> serializer.parse("not json")).isInstanceOf(InvalidEventException.class)
                .isInstanceOf(NonRetryableEventException.class);
        assertThatThrownBy(() -> serializer.parse("{}")).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> serializer.parse("""
                {"eventId":"%s","eventType":"X","eventVersion":0,"payload":{"a":1}}""".formatted(UUID.randomUUID())))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> serializer.parse("""
                {"eventId":"%s","eventType":"X","eventVersion":1}""".formatted(UUID.randomUUID())))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> serializer.parse("""
                {"eventId":"not-a-uuid","eventType":"X","eventVersion":1,"payload":{}}"""))
                .isInstanceOf(InvalidEventException.class);
    }

    @Test
    void payloadOfWrongShapeIsRejected() {
        EventEnvelope<JsonNode> raw = serializer.parse("""
                {"eventId":"%s","eventType":"ProductCreated","eventVersion":1,"payload":{"productId":"nope"}}"""
                .formatted(UUID.randomUUID()));

        assertThatThrownBy(() -> serializer.convert(raw.payload(), ProductEvents.ProductCreated.class))
                .isInstanceOf(InvalidEventException.class);
    }
}

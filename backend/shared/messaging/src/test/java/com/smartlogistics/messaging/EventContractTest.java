package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.events.InventoryEvents;
import com.smartlogistics.events.OrderEvents;
import com.smartlogistics.events.ProductEvents;
import com.smartlogistics.events.ShipmentEvents;
import com.smartlogistics.events.WarehouseEvents;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVENT SOZLESME TESTI (producer/consumer uyumu). Her payload kaydi icin {@code src/test/resources/contracts/events/*.json}
 * altinda "altin dosya" vardir; bu, yayinlanmis sozlesmenin kendisidir.
 * <ul>
 *   <li><b>Uretici tarafi:</b> alan eklemek/silmek/yeniden adlandirmak/tipini degistirmek altin dosyayla uyusmazlik uretir
 *       ve testi kirar. Geriye uyumlu (alan ekleyen) degisiklikte altin dosyayi bilincli olarak guncelleyin; kirici degisiklik
 *       yeni bir {@code eventVersion} gerektirir (docs/events/README.md).</li>
 *   <li><b>Tuketici tarafi (tolerant reader):</b> altin JSON'a bilinmeyen alanlar eklense de, bu alanlar eksik olsa da
 *       tuketici okuyabilmelidir.</li>
 *   <li><b>Kapsam:</b> bir payload kaydi eklenir de altin dosyasi eklenmezse test kirilir.</li>
 * </ul>
 * Altin dosyalari yeniden uretmek icin: {@code ./mvnw -pl shared/messaging -am test -Dtest=EventContractTest -Dcontracts.update=true}
 */
class EventContractTest {

    private static final boolean UPDATE = Boolean.getBoolean("contracts.update");
    private static final ObjectMapper PRETTY = JsonMapper.builder().build();
    private final EventSerializer serializer = new EventSerializer();

    private static List<Class<?>> payloadTypes() {
        return Stream.of(ProductEvents.class, WarehouseEvents.class, InventoryEvents.class, OrderEvents.class,
                        ShipmentEvents.class)
                .flatMap(c -> Arrays.stream(c.getDeclaredClasses()))
                .filter(Class::isRecord)
                .sorted(java.util.Comparator.comparing(Class::getSimpleName))
                .toList();
    }

    @TestFactory
    Stream<DynamicTest> everyPayloadMatchesItsPublishedContract() {
        return payloadTypes().stream().map(type -> DynamicTest.dynamicTest(type.getSimpleName(), () -> {
            Object sample = sample(type, "payload", 0);
            EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                    type.getSimpleName(), 1, "Aggregate", "agg-1", Instant.parse("2026-01-01T00:00:00Z"), "corr-1",
                    "cause-1", "producer", sample);
            JsonNode actual = PRETTY.readTree(serializer.serialize(envelope)).get("payload");

            Path golden = Path.of("src/test/resources/contracts/events/" + type.getSimpleName() + ".v1.json");
            if (UPDATE) {
                Files.createDirectories(golden.getParent());
                Files.writeString(golden, PRETTY.writerWithDefaultPrettyPrinter().writeValueAsString(actual) + "\n");
            }
            JsonNode expected = readGolden(type);
            assertThat(actual).as("""
                    %s no longer matches its published contract (contracts/events/%s.v1.json).
                    A removed/renamed/retyped field BREAKS consumers: introduce a new eventVersion instead.
                    For an intentional, backwards-compatible (additive) change, regenerate the golden file with -Dcontracts.update=true.
                    """.formatted(type.getSimpleName(), type.getSimpleName())).isEqualTo(expected);
        }));
    }

    @TestFactory
    Stream<DynamicTest> consumersReadThePublishedContractAndTolerateAdditiveChanges() {
        return payloadTypes().stream().map(type -> DynamicTest.dynamicTest(type.getSimpleName(), () -> {
            JsonNode golden = readGolden(type);
            Object sample = sample(type, "payload", 0);

            // 1) altin dosya tipli kayda eksiksiz cevrilir
            assertThat(serializer.convert(golden, type)).isEqualTo(sample);

            // 2) uretici gelecekte alan eklerse (en ustte ve ic icede) tuketici kirilmaz
            ObjectNode extended = (ObjectNode) golden.deepCopy();
            extended.put("fieldAddedByAFutureProducer", "x");
            extended.putObject("anotherNewObject").put("nested", 1);
            extended.properties().forEach(e -> {
                if (e.getValue().isArray() && !e.getValue().isEmpty() && e.getValue().get(0).isObject()) {
                    ((ObjectNode) e.getValue().get(0)).put("newNestedField", true);
                }
            });
            assertThat(serializer.convert(extended, type)).isEqualTo(sample);
        }));
    }

    @Test
    void everyPayloadRecordHasAGoldenContractFile() throws IOException {
        List<String> missing = new ArrayList<>();
        for (Class<?> type : payloadTypes()) {
            String resource = "contracts/events/" + type.getSimpleName() + ".v1.json";
            if (UPDATE) {
                continue;
            }
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                if (in == null) {
                    missing.add(resource);
                }
            }
        }
        assertThat(missing).as("a new event payload needs a golden contract file (generate with -Dcontracts.update=true)")
                .isEmpty();
    }

    @Test
    void theEnvelopeKeepsItsPublishedShape() throws IOException {
        EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "X", 1, "Aggregate", "agg-1", Instant.parse("2026-01-01T00:00:00Z"), "corr-1", "cause-1", "producer",
                Map.of("k", "v"));
        JsonNode json = PRETTY.readTree(serializer.serialize(envelope));

        List<String> fields = new ArrayList<>();
        json.propertyNames().forEach(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("eventId", "eventType", "eventVersion", "aggregateType",
                "aggregateId", "occurredAt", "correlationId", "causationId", "producer", "payload");
    }

    // ------------------------------------------------------------------ yardimcilar

    private static JsonNode readGolden(Class<?> type) throws IOException {
        String resource = "contracts/events/" + type.getSimpleName() + ".v1.json";
        try (InputStream in = EventContractTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("golden contract file %s", resource).isNotNull();
            return PRETTY.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** Kaydin her bileseni icin deterministik ornek deger uretir (tum alanlar DOLU: bos alan sozlesmeyi gizlemesin). */
    private static Object sample(Type type, String name, int depth) throws ReflectiveOperationException {
        if (depth > 6) {
            throw new IllegalStateException("contract sample too deep at " + name);
        }
        Class<?> raw = type instanceof ParameterizedType p ? (Class<?>) p.getRawType() : (Class<?>) type;
        if (raw == UUID.class) {
            return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        }
        if (raw == String.class) {
            return "sample-" + name;
        }
        if (raw == BigDecimal.class) {
            return new BigDecimal("1.5");
        }
        if (raw == int.class || raw == Integer.class) {
            return 3;
        }
        if (raw == long.class || raw == Long.class) {
            return 4L;
        }
        if (raw == boolean.class || raw == Boolean.class) {
            return true;
        }
        if (raw == Instant.class) {
            return Instant.parse("2026-01-02T03:04:05Z");
        }
        if (raw.isEnum()) {
            return raw.getEnumConstants()[0];
        }
        if (raw == List.class) {
            Type element = ((ParameterizedType) type).getActualTypeArguments()[0];
            return List.of(sample(element, name + "Item", depth + 1));
        }
        if (raw.isRecord()) {
            RecordComponent[] components = raw.getRecordComponents();
            Class<?>[] types = Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new);
            Constructor<?> ctor = raw.getDeclaredConstructor(types);
            Object[] args = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                args[i] = sample(components[i].getGenericType(), components[i].getName(), depth + 1);
            }
            return ctor.newInstance(args);
        }
        throw new IllegalStateException("No contract sample rule for " + type + " (" + name
                + "): add one to EventContractTest.sample");
    }
}

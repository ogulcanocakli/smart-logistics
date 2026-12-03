package com.smartlogistics.messaging;

import com.smartlogistics.events.EventEnvelope;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Bir tuketicinin destekledigi (eventType, eventVersion) -> handler kayitlari. */
public final class EventHandlers {

    record Key(String type, int version) {
    }

    record Registration<T>(Class<T> payloadType, Consumer<EventEnvelope<T>> handler) {
    }

    private final Map<Key, Registration<?>> registrations = new HashMap<>();
    private final Set<String> knownTypes = new HashSet<>();

    public static EventHandlers create() {
        return new EventHandlers();
    }

    public <T> EventHandlers on(String eventType, int version, Class<T> payloadType,
                                Consumer<EventEnvelope<T>> handler) {
        registrations.put(new Key(eventType, version), new Registration<>(payloadType, handler));
        knownTypes.add(eventType);
        return this;
    }

    boolean knows(String eventType) {
        return knownTypes.contains(eventType);
    }

    Registration<?> find(String eventType, int version) {
        return registrations.get(new Key(eventType, version));
    }
}

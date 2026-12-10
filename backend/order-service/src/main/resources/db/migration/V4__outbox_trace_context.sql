-- Outbox satirinin olustugu andaki W3C trace baglami (traceparent): relay, olayi Kafka'ya yazarken izi surdurur (ADR-018).
ALTER TABLE outbox_events ADD COLUMN trace_context VARCHAR(64);

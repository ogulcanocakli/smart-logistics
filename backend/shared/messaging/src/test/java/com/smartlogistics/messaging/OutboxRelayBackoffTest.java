package com.smartlogistics.messaging;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxRelayBackoffTest {

    private OutboxRelay relay() {
        MessagingProperties props = new MessagingProperties(
                new MessagingProperties.Outbox(new MessagingProperties.Outbox.Relay(true, Duration.ofMillis(500)),
                        100, Duration.ofSeconds(1), Duration.ofSeconds(30), Duration.ofSeconds(10),
                        Duration.ofDays(7)),
                new MessagingProperties.Inbox(Duration.ofDays(30)),
                new MessagingProperties.Consumer(3, Duration.ofMillis(500), 2.0, Duration.ofSeconds(5), ".DLT"),
                Duration.ofHours(1));
        return new OutboxRelay(null, null, null, props, Clock.systemUTC());
    }

    @Test
    void backoffDoublesAndIsCapped() {
        OutboxRelay relay = relay();

        assertThat(relay.backoff(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(relay.backoff(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(relay.backoff(3)).isEqualTo(Duration.ofSeconds(4));
        assertThat(relay.backoff(5)).isEqualTo(Duration.ofSeconds(16));
        assertThat(relay.backoff(6)).isEqualTo(Duration.ofSeconds(30));
        assertThat(relay.backoff(1000)).isEqualTo(Duration.ofSeconds(30));
    }
}

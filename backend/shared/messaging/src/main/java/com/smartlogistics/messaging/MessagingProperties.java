package com.smartlogistics.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "messaging")
public record MessagingProperties(
        @DefaultValue Outbox outbox,
        @DefaultValue Inbox inbox,
        @DefaultValue Consumer consumer,
        @DefaultValue("1h") Duration cleanupInterval) {

    public record Outbox(
            @DefaultValue Relay relay,
            @DefaultValue("100") int batchSize,
            @DefaultValue("1s") Duration minBackoff,
            @DefaultValue("30s") Duration maxBackoff,
            @DefaultValue("10s") Duration sendTimeout,
            @DefaultValue("7d") Duration retention) {

        public record Relay(@DefaultValue("true") boolean enabled, @DefaultValue("500ms") Duration pollInterval) {
        }
    }

    public record Inbox(@DefaultValue("30d") Duration retention) {
    }

    public record Consumer(
            /** Ilk denemeden sonraki yeniden deneme sayisi (toplam deneme = maxRetries + 1). */
            @DefaultValue("3") int maxRetries,
            @DefaultValue("500ms") Duration initialInterval,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("5s") Duration maxInterval,
            @DefaultValue(".DLT") String dltSuffix) {
    }
}

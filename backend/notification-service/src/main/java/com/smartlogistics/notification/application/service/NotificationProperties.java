package com.smartlogistics.notification.application.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/** notification.* ayarlari. */
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(@DefaultValue Relay relay, @DefaultValue Worker worker,
                                     @DefaultValue Email email) {

    public record Relay(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("2s") Duration interval,
            @DefaultValue("50") int batchSize,
            /** QUEUED'ta bu sureden uzun kalan gorev kayip sayilir ve yeniden kuyruga alinir. */
            @DefaultValue("5m") Duration requeueAfter) {
    }

    /** Engelleyici yeniden deneme: gecici hatada worker ayni mesaj uzerinde ustel bekleyerek tekrar dener. */
    public record Worker(
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("1s") Duration initialBackoff,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("10s") Duration maxBackoff) {
    }

    public record Email(@DefaultValue("noreply@smartlogistics.local") String from, @DefaultValue Mock mock) {

        public record Mock(@DefaultValue("fail.example") List<String> failingDomains) {
        }
    }
}

package com.smartlogistics.search.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** search.* ayarlari. */
@ConfigurationProperties(prefix = "search")
public record SearchProperties(@DefaultValue Elasticsearch elasticsearch, @DefaultValue Index index,
                               @DefaultValue Rebuild rebuild) {

    public record Elasticsearch(@DefaultValue("http://localhost:9200") String uri, String username, String password,
                                @DefaultValue("2s") Duration connectTimeout, @DefaultValue("10s") Duration readTimeout) {
    }

    public record Index(@DefaultValue("1") int shards, @DefaultValue("0") int replicas,
                        /** Acilista Elasticsearch'in hazir olmasi icin deneme sayisi ve araligi (basarisizlikta acilis engellenmez). */
                        @DefaultValue("20") int initAttempts, @DefaultValue("3s") Duration initDelay) {
    }

    public record Rebuild(@DefaultValue("500") int batchSize, @DefaultValue("30s") Duration idleTimeout) {
    }
}

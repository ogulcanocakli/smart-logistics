package com.smartlogistics.reporting.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "reporting")
public record ReportingProperties(@DefaultValue Rebuild rebuild) {

    public record Rebuild(@DefaultValue("30s") Duration idleTimeout) {
    }
}

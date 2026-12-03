package com.smartlogistics.order.infrastructure.configuration;

import com.smartlogistics.order.application.service.SagaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SagaProperties.class)
public class SagaConfiguration {
}

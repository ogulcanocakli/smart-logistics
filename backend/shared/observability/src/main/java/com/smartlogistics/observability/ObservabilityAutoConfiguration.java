package com.smartlogistics.observability;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(jakarta.servlet.Filter.class)
public class ObservabilityAutoConfiguration {

    @Bean
    public CorrelationIdServletFilter correlationIdServletFilter() {
        return new CorrelationIdServletFilter();
    }
}

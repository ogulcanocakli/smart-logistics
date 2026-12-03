package com.smartlogistics.shipment.infrastructure.configuration;

import com.smartlogistics.shipment.application.service.ShipmentProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ShipmentProperties.class)
public class ShipmentConfiguration {
}

package com.smartlogistics.order.infrastructure.messaging;

import com.smartlogistics.order.application.service.SagaTimeoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class SagaTimeoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(SagaTimeoutScheduler.class);

    private final SagaTimeoutService service;

    SagaTimeoutScheduler(SagaTimeoutService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${order.saga.timeout-check-interval:15s}")
    void check() {
        try {
            int handled = service.processOverdue();
            if (handled > 0) {
                log.info("Saga timeout check handled {} order(s)", handled);
            }
        } catch (RuntimeException e) {
            log.warn("Saga timeout check failed, will retry: {}", e.toString());
        }
    }
}

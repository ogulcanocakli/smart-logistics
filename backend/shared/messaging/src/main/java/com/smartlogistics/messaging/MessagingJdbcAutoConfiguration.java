package com.smartlogistics.messaging;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/**
 * Outbox, inbox ve bakim: yalnizca bir JdbcClient (PostgreSQL) varsa. Servis tarafi gereksinimleri: outbox_events /
 * processed_events tablolari (kendi Flyway migration'i), uygulama adi (spring.application.name).
 * Veritabanisiz servisler (Search) bu bean'leri almaz.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"})
@ConditionalOnClass(JdbcClient.class)
@ConditionalOnBean(JdbcClient.class)
@EnableScheduling
public class MessagingJdbcAutoConfiguration {

    @Bean
    public OutboxRepository outboxRepository(JdbcClient jdbc) {
        return new OutboxRepository(jdbc);
    }

    @Bean
    public OutboxEventPublisher outboxEventPublisher(OutboxRepository repository, EventSerializer serializer,
                                                     ObjectProvider<Clock> clock,
                                                     @Value("${spring.application.name}") String producer) {
        return new OutboxEventPublisher(repository, serializer, clock.getIfAvailable(Clock::systemUTC), producer);
    }

    @Bean
    @ConditionalOnProperty(prefix = "messaging.outbox.relay", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public OutboxRelay outboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafka,
                                   PlatformTransactionManager txManager, MessagingProperties properties,
                                   ObjectProvider<Clock> clock) {
        return new OutboxRelay(repository, kafka, txManager, properties, clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public ProcessedEventRepository processedEventRepository(JdbcClient jdbc) {
        return new ProcessedEventRepository(jdbc);
    }

    @Bean
    public InboxProcessor inboxProcessor(ProcessedEventRepository repository, PlatformTransactionManager txManager,
                                         ObjectProvider<Clock> clock) {
        return new InboxProcessor(repository, txManager, clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public MessagingMaintenance messagingMaintenance(OutboxRepository outbox, ProcessedEventRepository processed,
                                                     MessagingProperties properties, ObjectProvider<Clock> clock) {
        return new MessagingMaintenance(outbox, processed, properties, clock.getIfAvailable(Clock::systemUTC));
    }
}

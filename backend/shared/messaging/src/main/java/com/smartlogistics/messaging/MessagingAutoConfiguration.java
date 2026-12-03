package com.smartlogistics.messaging;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.util.backoff.ExponentialBackOff;

import java.time.Clock;

/**
 * Servislere outbox, inbox ve Kafka hata yonetimini ekler.
 * Servis tarafi gereksinimleri: outbox_events / processed_events tablolari (kendi Flyway migration'i),
 * uygulama adi (spring.application.name) ve spring.kafka.* yapilandirmasi.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"})
@EnableConfigurationProperties(MessagingProperties.class)
@EnableScheduling
public class MessagingAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MessagingAutoConfiguration.class);

    @Bean
    public EventSerializer eventSerializer() {
        return new EventSerializer();
    }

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
    public EventDispatcher eventDispatcher(EventSerializer serializer, InboxProcessor inbox) {
        return new EventDispatcher(serializer, inbox);
    }

    @Bean
    public MessagingMaintenance messagingMaintenance(OutboxRepository outbox, ProcessedEventRepository processed,
                                                     MessagingProperties properties, ObjectProvider<Clock> clock) {
        return new MessagingMaintenance(outbox, processed, properties, clock.getIfAvailable(Clock::systemUTC));
    }

    /**
     * Tuketici hata politikasi (Boot, tek bir CommonErrorHandler bean'ini varsayilan listener factory'ye baglar):
     * gecici hatalar ustel backoff ile yeniden denenir; kalici hatalar veya denemeler tukenince mesaj
     * {@code <topic>.DLT}'ye (orijinal key/value/header + hata bilgisiyle) yazilir ve offset ilerletilir.
     */
    @Bean
    public CommonErrorHandler messagingErrorHandler(KafkaTemplate<String, String> kafka,
                                                    MessagingProperties properties) {
        MessagingProperties.Consumer cfg = properties.consumer();
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> new TopicPartition(record.topic() + cfg.dltSuffix(), -1));

        ExponentialBackOff backOff = new ExponentialBackOff(cfg.initialInterval().toMillis(), cfg.multiplier());
        backOff.setMaxInterval(cfg.maxInterval().toMillis());
        backOff.setMaxAttempts(cfg.maxRetries());

        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            log.error("Dead-lettering record topic={} partition={} offset={} key={}: {}", record.topic(),
                    record.partition(), record.offset(), record.key(), ex.toString());
            recoverer.accept(record, ex);
        }, backOff);
        handler.addNotRetryableExceptions(NonRetryableEventException.class);
        return handler;
    }
}

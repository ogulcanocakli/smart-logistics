package com.smartlogistics.messaging;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import java.time.Clock;

/**
 * Kafka tarafi: event serializer, dispatcher ve tuketici hata politikasi (DLT). JDBC gerektirmez.
 * Outbox/inbox/bakim {@link MessagingJdbcAutoConfiguration}'dadir (yalnizca JdbcClient varsa).
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"})
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MessagingAutoConfiguration.class);

    /** Mesajlasma metrikleri; MeterRegistry yoksa (metrik kapali) hicbir sey kaydetmez. */
    @Bean
    public MessagingMetrics messagingMetrics(ObjectProvider<MeterRegistry> registry) {
        MeterRegistry r = registry.getIfAvailable();
        return r == null ? MessagingMetrics.NOOP : new MessagingMetrics(r);
    }

    @Bean
    public EventSerializer eventSerializer() {
        return new EventSerializer();
    }

    /**
     * Event'leri ayristirip handler'a yonlendirir. Inbox (PostgreSQL) varsa idempotency inbox ile saglanir; yoksa
     * (Search gibi veritabanisiz projection servisleri) isi dogrudan calistirir: o durumda handler'lar dogal olarak
     * idempotent olmalidir.
     */
    @Bean
    public EventDispatcher eventDispatcher(EventSerializer serializer, ObjectProvider<EventProcessing> processing) {
        return new EventDispatcher(serializer, processing.getIfAvailable(DirectEventProcessing::new));
    }

    /**
     * Tuketici hata politikasi (Boot, tek bir CommonErrorHandler bean'ini varsayilan listener factory'ye baglar):
     * gecici hatalar ustel backoff ile yeniden denenir; kalici hatalar veya denemeler tukenince mesaj
     * {@code <topic>.DLT}'ye (orijinal key/value/header + hata bilgisiyle) yazilir ve offset ilerletilir.
     */
    @Bean
    public CommonErrorHandler messagingErrorHandler(KafkaTemplate<String, String> kafka,
                                                    MessagingProperties properties, MessagingMetrics metrics) {
        MessagingProperties.Consumer cfg = properties.consumer();
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, ex) -> new TopicPartition(record.topic() + cfg.dltSuffix(), -1));

        ExponentialBackOff backOff = new ExponentialBackOff(cfg.initialInterval().toMillis(), cfg.multiplier());
        backOff.setMaxInterval(cfg.maxInterval().toMillis());
        backOff.setMaxAttempts(cfg.maxRetries());

        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            log.error("Dead-lettering record topic={} partition={} offset={} key={}: {}", record.topic(),
                    record.partition(), record.offset(), record.key(), ex.toString());
            metrics.deadLettered(record.topic());
            recoverer.accept(record, ex);
        }, backOff);
        handler.addNotRetryableExceptions(NonRetryableEventException.class);
        return handler;
    }
}

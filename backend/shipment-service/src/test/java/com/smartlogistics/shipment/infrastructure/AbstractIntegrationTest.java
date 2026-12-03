package com.smartlogistics.shipment.infrastructure;

import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.springframework.context.annotation.Import;
import com.smartlogistics.events.Topics;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.errors.TopicExistsException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * PostgreSQL, MongoDB ve Kafka container'lari tum integration test siniflari arasinda paylasilir (singleton).
 *
 * <p>Mesajlasma testleri disindaki context'lerde outbox relay ve Kafka listener'lari KAPALIDIR; onbellekte kalan
 * eski context'ler baska testlerin outbox satirlarini yayinlamasin veya mesajlarini tuketmesin diye.
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {"messaging.outbox.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    static {
        POSTGRES.start();
        MONGO.start();
        KAFKA.start();
        createTopics(Topics.ORDER_EVENTS, Topics.SHIPMENT_EVENTS, Topics.ORDER_EVENTS + Topics.DLT_SUFFIX,
                Topics.SHIPMENT_EVENTS + Topics.DLT_SUFFIX);
    }

    static void createTopics(String... names) {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(Arrays.stream(names).map(n -> new NewTopic(n, 3, (short) 1)).toList()).values()
                    .forEach((name, future) -> {
                        try {
                            future.get();
                        } catch (ExecutionException e) {
                            if (!(e.getCause() instanceof TopicExistsException)) {
                                throw new IllegalStateException("Could not create topic " + name, e.getCause());
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.mongodb.uri", () -> MONGO.getReplicaSetUrl("shipment_test"));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}

package com.smartlogistics.inventory.infrastructure;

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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * PostgreSQL, Redis ve Kafka container'lari tum integration test siniflari arasinda paylasilir (singleton).
 *
 * <p>Onbellekte kalan eski Spring context'leri ayni veritabani/Kafka'yi kullandigi icin, mesajlasma testi disindaki
 * context'lerde outbox relay ve Kafka listener'lari KAPALIDIR; aksi halde eski context'ler baska testlerin
 * outbox satirlarini yayinlar veya mesajlarini tuketirdi. Mesajlasma testi bunu kendi @SpringBootTest'inde acar.
 */
@SpringBootTest(properties = {"messaging.outbox.relay.enabled=false", "spring.kafka.listener.auto-startup=false"})
@Import(TestSecurityConfiguration.class)
abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    static {
        POSTGRES.start();
        REDIS.start();
        KAFKA.start();
        // Gercek yiginda topic'leri kafka-init olusturur; testlerde de onceden olusturulur. Boylece "topic metadata'da yok"
        // beklemeleri (otomatik olusturma gecikmesi) yuk altinda testleri kirmaz.
        createTopics(Topics.PRODUCT_EVENTS, Topics.WAREHOUSE_EVENTS, Topics.INVENTORY_EVENTS, Topics.ORDER_EVENTS,
                Topics.PRODUCT_EVENTS + Topics.DLT_SUFFIX, Topics.WAREHOUSE_EVENTS + Topics.DLT_SUFFIX,
                Topics.ORDER_EVENTS + Topics.DLT_SUFFIX);
    }

    static void createTopics(String... names) {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            List<NewTopic> topics = Arrays.stream(names).map(n -> new NewTopic(n, 3, (short) 1)).toList();
            admin.createTopics(topics).values().forEach((name, future) -> {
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
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}

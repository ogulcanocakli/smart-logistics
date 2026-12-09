package com.smartlogistics.reporting;

import com.smartlogistics.events.Topics;
import com.smartlogistics.security.testing.TestSecurityConfiguration;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.errors.TopicExistsException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * PostgreSQL ve Kafka container'lari paylasilir. Varsayilan context'te Kafka listener'lari KAPALIDIR; canli tuketici ve
 * yeniden olusturma testleri bunlari kendi @SpringBootTest'inde acar ve @DirtiesContext ile kapatir.
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false"})
public abstract class AbstractIntegrationTest {

    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    public static final List<String> TOPICS = List.of(Topics.ORDER_EVENTS, Topics.SHIPMENT_EVENTS, Topics.INVENTORY_EVENTS,
            Topics.WAREHOUSE_EVENTS);

    static {
        POSTGRES.start();
        KAFKA.start();
        List<String> all = new ArrayList<>(TOPICS);
        TOPICS.forEach(t -> all.add(t + Topics.DLT_SUFFIX));
        createTopics(all);
    }

    static void createTopics(List<String> names) {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(names.stream().map(n -> new NewTopic(n, 3, (short) 1)).toList()).values()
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
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}

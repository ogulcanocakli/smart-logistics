package com.smartlogistics.notification.infrastructure;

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
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * PostgreSQL, Kafka ve RabbitMQ container'lari tum integration testlerde paylasilir. Varsayilan context'te relay, worker
 * ve Kafka listener KAPALIDIR (cache'teki eski context'ler baska testlerin verisine dokunmasin); teslimat hattini
 * deneyen testler bunlari kendi @SpringBootTest'inde acar ve @DirtiesContext ile context'i kapatir.
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {"notification.relay.enabled=false", "notification.worker.enabled=false",
        "spring.kafka.listener.auto-startup=false"})
public abstract class AbstractIntegrationTest {

    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");
    public static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    static {
        POSTGRES.start();
        KAFKA.start();
        RABBIT.start();
        createTopics(Topics.ORDER_EVENTS, Topics.ORDER_EVENTS + Topics.DLT_SUFFIX);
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
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }
}

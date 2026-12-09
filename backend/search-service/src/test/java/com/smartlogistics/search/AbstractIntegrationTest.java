package com.smartlogistics.search;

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
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.kafka.KafkaContainer;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * Elasticsearch ve Kafka container'lari tum integration testlerde paylasilir. Varsayilan context'te Kafka listener'lari
 * KAPALIDIR (cache'teki eski context'ler baska testlerin verisine dokunmasin); canli tuketici/yeniden olusturma testleri
 * bunlari kendi @SpringBootTest'inde acar ve @DirtiesContext ile context'i kapatir.
 */
@Import(TestSecurityConfiguration.class)
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "search.index.init-attempts=3",
        "search.index.init-delay=1s"})
public abstract class AbstractIntegrationTest {

    public static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            "docker.elastic.co/elasticsearch/elasticsearch:9.2.0")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("action.auto_create_index", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false");
    public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    public static final String[] TOPICS = {Topics.PRODUCT_EVENTS, Topics.ORDER_EVENTS, Topics.SHIPMENT_EVENTS};

    static {
        ELASTICSEARCH.start();
        KAFKA.start();
        String[] all = Arrays.copyOf(TOPICS, TOPICS.length * 2);
        for (int i = 0; i < TOPICS.length; i++) {
            all[TOPICS.length + i] = TOPICS[i] + Topics.DLT_SUFFIX;
        }
        createTopics(all);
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
        registry.add("search.elasticsearch.uri", () -> "http://" + ELASTICSEARCH.getHttpHostAddress());
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}

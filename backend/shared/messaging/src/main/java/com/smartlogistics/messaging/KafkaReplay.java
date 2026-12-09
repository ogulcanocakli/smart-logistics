package com.smartlogistics.messaging;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Projection'larin (arama indeksi, rapor read model'i) Kafka olaylarindan YENIDEN OLUSTURULMASI icin ortak parcalar:
 * grupsuz (offset commit etmeyen) bir tuketiciyle bir topic'i belirli bir noktadan o anki sona oynatma ve canli
 * {@code @KafkaListener} container'larini duraklatma/surdurme. Olaylarin Kafka'da saklandigi varsayilir (retention.ms=-1).
 */
public final class KafkaReplay {

    private final String bootstrapServers;

    public KafkaReplay(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    /**
     * {@code topic}'i {@code start} offset'lerinden (olmayan partition icin baslangictan) cagri ANINDAKI sona kadar oynatir.
     * Anlik goruntunun otesindeki kayitlar atlanir (sonraki asamada oynatilir). Hedefe ulasmadan {@code idleTimeout}
     * boyunca hic kayit gelmezse {@link IllegalStateException}.
     *
     * @return ulasilan son offset'ler (bir sonraki yetisme asamasinin baslangici)
     */
    public Map<TopicPartition, Long> replay(String topic, Map<TopicPartition, Long> start, Duration idleTimeout,
                                            Consumer<ConsumerRecord<String, String>> handler) {
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProperties())) {
            List<TopicPartition> partitions = consumer.partitionsFor(topic).stream()
                    .map(info -> new TopicPartition(topic, info.partition())).toList();
            consumer.assign(partitions);
            List<TopicPartition> fromBeginning = new ArrayList<>();
            for (TopicPartition tp : partitions) {
                if (start.containsKey(tp)) {
                    consumer.seek(tp, start.get(tp));
                } else {
                    fromBeginning.add(tp);
                }
            }
            if (!fromBeginning.isEmpty()) {
                consumer.seekToBeginning(fromBeginning);
            }
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            List<TopicPartition> remaining = new ArrayList<>(partitions);
            remaining.removeIf(tp -> consumer.position(tp) >= end.get(tp));
            long lastProgress = System.nanoTime();
            while (!remaining.isEmpty()) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (records.isEmpty()) {
                    if (System.nanoTime() - lastProgress > idleTimeout.toNanos()) {
                        throw new IllegalStateException("Replay of " + topic + " stalled before reaching offsets " + end);
                    }
                    continue;
                }
                lastProgress = System.nanoTime();
                for (ConsumerRecord<String, String> record : records) {
                    TopicPartition tp = new TopicPartition(record.topic(), record.partition());
                    if (record.offset() < end.get(tp)) {
                        handler.accept(record);
                    }
                }
                remaining.removeIf(tp -> consumer.position(tp) >= end.get(tp));
            }
            return end;
        }
    }

    private Properties consumerProperties() {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "replay-" + UUID.randomUUID());
        p.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, "500");
        return p;
    }

    /** Calisan canli container'lari duraklatir ve gercekten duraklayana (islemdeki kayit bitene) kadar bekler. */
    public static void pauseListeners(KafkaListenerEndpointRegistry registry) throws InterruptedException {
        List<MessageListenerContainer> active = registry.getListenerContainers().stream()
                .filter(MessageListenerContainer::isRunning).toList();
        active.forEach(MessageListenerContainer::pause);
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (active.stream().anyMatch(c -> !c.isContainerPaused())) {
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("Live consumers did not pause in time");
            }
            Thread.sleep(100);
        }
    }

    public static void resumeListeners(KafkaListenerEndpointRegistry registry) {
        registry.getListenerContainers().forEach(c -> {
            try {
                c.resume();
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(KafkaReplay.class)
                        .warn("Could not resume listener container {}: {}", c.getListenerId(), e.toString());
            }
        });
    }
}

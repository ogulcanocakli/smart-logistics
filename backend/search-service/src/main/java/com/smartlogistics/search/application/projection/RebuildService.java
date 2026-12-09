package com.smartlogistics.search.application.projection;

import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.messaging.KafkaReplay;
import com.smartlogistics.search.config.SearchProperties;
import com.smartlogistics.search.infrastructure.elasticsearch.ElasticsearchGateway;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexManager;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Arama indekslerini Kafka olaylarindan bastan YENIDEN OLUSTURUR (blueprint: "indeks silinip yeniden olusturulabilir").
 *
 * <ol>
 *   <li>Yeni fiziksel indeksler kurulur (alias'lar eski indekslerde kalir; arama kesintisiz).</li>
 *   <li>Ayri, grupsuz bir tuketici her topic'i baslangictan o anki sonuna kadar oynatir ve yeni indekslere yazar
 *       (canli tuketiciler bu sirada eski indekse yazmaya devam eder).</li>
 *   <li>Canli tuketiciler DURAKLATILIR; ilk asamadan sonra gelen olaylar da oynatilir (yetisme).</li>
 *   <li>Yeni indeksler yenilenir, alias'lar ATOMIK olarak yeni indekslere tasinir, eski indeksler silinir.</li>
 *   <li>Canli tuketiciler devam eder; kendi offset'lerinden okurken yeniden isledikleri olaylar zararsizdir
 *       (projection'lar idempotent).</li>
 * </ol>
 * Hata olursa yeni indeksler silinir, eskiler dokunulmaz kalir. Tek ornek varsayilir (durum bellektedir).
 * Gereksinim: olaylar Kafka'da saklanmali (compose'ta {@code retention.ms=-1}).
 */
@Service
public class RebuildService {

    private static final Logger log = LoggerFactory.getLogger(RebuildService.class);

    static final List<String> TOPICS = List.of(Topics.PRODUCT_EVENTS, Topics.ORDER_EVENTS, Topics.SHIPMENT_EVENTS);
    private static final String CONSUMER_NAME = "search.rebuild";

    public enum State { IDLE, RUNNING, COMPLETED, FAILED }

    public record Status(State state, Instant startedAt, Instant finishedAt, Map<String, Long> processed, long skipped,
                         Map<String, String> indices, String error) {
    }

    private final IndexManager indexManager;
    private final ProjectionWriter writer;
    private final EventDispatcher dispatcher;
    private final KafkaListenerEndpointRegistry listeners;
    private final SearchProperties properties;
    private final ElasticsearchGateway es;
    private final KafkaReplay replayer;

    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Status> status = new AtomicReference<>(
            new Status(State.IDLE, null, null, Map.of(), 0, Map.of(), null));
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "search-rebuild");
        t.setDaemon(true);
        return t;
    });

    public RebuildService(IndexManager indexManager, ProjectionWriter writer, EventDispatcher dispatcher,
                          KafkaListenerEndpointRegistry listeners, SearchProperties properties, ElasticsearchGateway es,
                          @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        this.indexManager = indexManager;
        this.writer = writer;
        this.dispatcher = dispatcher;
        this.listeners = listeners;
        this.properties = properties;
        this.es = es;
        this.replayer = new KafkaReplay(bootstrapServers);
    }

    public Status status() {
        return status.get();
    }

    /** Arka planda baslatir; zaten calisiyorsa {@link RebuildInProgressException}. */
    public Status start() {
        if (!running.compareAndSet(false, true)) {
            throw new RebuildInProgressException();
        }
        Status started = new Status(State.RUNNING, Instant.now(), null, Map.of(), 0, Map.of(), null);
        status.set(started);
        executor.submit(this::run);
        return started;
    }

    // ------------------------------------------------------------------ calisma

    private void run() {
        Run run = new Run();
        boolean paused = false;
        try {
            for (IndexEntity entity : IndexEntity.values()) {
                run.indices.put(entity, indexManager.createPhysicalIndex(entity));
            }
            publish(run, State.RUNNING, null);
            EventHandlers handlers = ProjectionHandlers.create(run::add);

            // Asama 1: canli tuketiciler calisirken baslangictan o anki sona.
            Map<String, Map<TopicPartition, Long>> firstEnd = new HashMap<>();
            for (String topic : TOPICS) {
                firstEnd.put(topic, replay(topic, Map.of(), handlers, run));
            }
            // Asama 2: canli tuketicileri durdur, arada gelenleri de oynat, alias'lari tasi.
            pauseListeners();
            paused = true;
            for (String topic : TOPICS) {
                replay(topic, firstEnd.get(topic), handlers, run);
            }
            run.flush();
            run.indices.values().forEach(es::refresh);
            indexManager.swapAndCleanup(run.indices);
            publish(run, State.COMPLETED, null);
            log.info("Search index rebuild completed: processed={} skipped={} indices={}", run.processed, run.skipped,
                    run.indices);
        } catch (Exception e) {
            log.error("Search index rebuild failed; keeping the existing indexes", e);
            indexManager.deleteQuietly(run.indices.values());
            publish(run, State.FAILED, e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (paused) {
                resumeListeners();
            }
            running.set(false);
        }
    }

    private void publish(Run run, State state, String error) {
        Map<String, String> names = new LinkedHashMap<>();
        run.indices.forEach((entity, index) -> names.put(entity.alias(), index));
        Status current = status.get();
        status.set(new Status(state, current.startedAt(),
                state == State.RUNNING ? null : Instant.now(), Map.copyOf(run.processed), run.skipped, names, error));
    }

    private Map<TopicPartition, Long> replay(String topic, Map<TopicPartition, Long> start, EventHandlers handlers,
                                             Run run) {
        return replayer.replay(topic, start, properties.rebuild().idleTimeout(), record -> process(topic, record, handlers, run));
    }

    private void process(String topic, ConsumerRecord<String, String> record, EventHandlers handlers, Run run) {
        try {
            dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
            run.processed.merge(topic, 1L, Long::sum);
        } catch (RuntimeException e) {
            // Canli tuketici de bu mesaji DLT'ye gonderirdi; yeniden olusturma tek bir bozuk kayit yuzunden durmaz.
            run.skipped++;
            log.warn("Skipping unreadable event during rebuild topic={} partition={} offset={}: {}", record.topic(),
                    record.partition(), record.offset(), e.toString());
        }
    }

    // ------------------------------------------------------------------ canli tuketici kontrolu

    private void pauseListeners() throws InterruptedException {
        KafkaReplay.pauseListeners(listeners);
    }

    private void resumeListeners() {
        KafkaReplay.resumeListeners(listeners);
    }

    /** Bir calismanin degisken durumu ve yazma tamponu (tek thread). */
    private final class Run {

        final Map<IndexEntity, String> indices = new EnumMap<>(IndexEntity.class);
        final Map<String, Long> processed = new LinkedHashMap<>();
        long skipped;
        private final List<ProjectionUpdate> buffer = new ArrayList<>();

        void add(List<ProjectionUpdate> updates) {
            buffer.addAll(updates);
            if (buffer.size() >= properties.rebuild().batchSize()) {
                flush();
            }
        }

        void flush() {
            if (!buffer.isEmpty()) {
                writer.apply(indices::get, List.copyOf(buffer));
                buffer.clear();
            }
        }
    }
}

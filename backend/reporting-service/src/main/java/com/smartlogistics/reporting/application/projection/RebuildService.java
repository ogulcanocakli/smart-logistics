package com.smartlogistics.reporting.application.projection;

import com.smartlogistics.events.Topics;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.messaging.KafkaReplay;
import com.smartlogistics.reporting.config.ReportingProperties;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Read model'i Kafka olaylarindan bastan YENIDEN OLUSTURUR. Search'un aksine tablolar YERINDE yeniden kurulur
 * (golge tablo/alias yok): rebuild suresince dashboard kismi/bos gorunur ve yanit {@code rebuilding: true} bildirir.
 *
 * <ol>
 *   <li>Canli tuketiciler duraklatilir;</li>
 *   <li>read model ve bu projection'in inbox kayitlari tek transaction'da temizlenir;</li>
 *   <li>her topic baslangictan o anki sona, ayni dispatcher/inbox ile oynatilir (tekrarlanan olaylar inbox'ta elenir);</li>
 *   <li>canli tuketiciler surdurulur: kendi offset'lerinden okurken yeniden isledikleri olaylar inbox'ta elenir.</li>
 * </ol>
 * Hata olursa durum FAILED olur ve read model KISMI kalir: islem yeniden calistirilmalidir (ADR-016). Tek ornek varsayilir.
 */
@Service
public class RebuildService {

    private static final Logger log = LoggerFactory.getLogger(RebuildService.class);

    static final List<String> TOPICS = List.of(Topics.WAREHOUSE_EVENTS, Topics.INVENTORY_EVENTS, Topics.ORDER_EVENTS,
            Topics.SHIPMENT_EVENTS);
    /** Canli tuketiciyle AYNI inbox anahtari: canli tuketicinin tekrar isledigi olaylar elenir. */
    private static final String CONSUMER_NAME = "reporting.projection";

    public enum State { IDLE, RUNNING, COMPLETED, FAILED }

    public record Status(State state, Instant startedAt, Instant finishedAt, Map<String, Long> processed, long skipped,
                         String error) {
    }

    private final EventDispatcher dispatcher;
    private final ReadModelRepository repository;
    private final KafkaListenerEndpointRegistry listeners;
    private final ReportingProperties properties;
    private final TransactionTemplate tx;
    private final KafkaReplay replayer;

    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Status> status = new AtomicReference<>(new Status(State.IDLE, null, null, Map.of(), 0, null));
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "reporting-rebuild");
        t.setDaemon(true);
        return t;
    });

    public RebuildService(EventDispatcher dispatcher, ReadModelRepository repository,
                          KafkaListenerEndpointRegistry listeners, ReportingProperties properties,
                          PlatformTransactionManager txManager,
                          @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers) {
        this.dispatcher = dispatcher;
        this.repository = repository;
        this.listeners = listeners;
        this.properties = properties;
        this.tx = new TransactionTemplate(txManager);
        this.replayer = new KafkaReplay(bootstrapServers);
    }

    public boolean isRunning() {
        return running.get();
    }

    public Status status() {
        return status.get();
    }

    public Status start() {
        if (!running.compareAndSet(false, true)) {
            throw new RebuildInProgressException();
        }
        Status started = new Status(State.RUNNING, Instant.now(), null, Map.of(), 0, null);
        status.set(started);
        executor.submit(this::run);
        return started;
    }

    private void run() {
        Map<String, Long> processed = new LinkedHashMap<>();
        long[] skipped = {0};
        boolean paused = false;
        try {
            KafkaReplay.pauseListeners(listeners);
            paused = true;
            tx.executeWithoutResult(s -> repository.clearAll(CONSUMER_NAME));
            EventHandlers handlers = ReportingHandlers.create(repository);
            for (String topic : TOPICS) {
                replayer.replay(topic, Map.of(), properties.rebuild().idleTimeout(), record -> {
                    try {
                        dispatcher.dispatch(CONSUMER_NAME, record.value(), handlers);
                        processed.merge(topic, 1L, Long::sum);
                    } catch (RuntimeException e) {
                        skipped[0]++;
                        log.warn("Skipping unreadable event during rebuild topic={} partition={} offset={}: {}",
                                record.topic(), record.partition(), record.offset(), e.toString());
                    }
                });
            }
            finish(State.COMPLETED, processed, skipped[0], null);
            log.info("Reporting read model rebuild completed: processed={} skipped={}", processed, skipped[0]);
        } catch (Exception e) {
            log.error("Reporting read model rebuild failed; the read model may be partial, run the rebuild again", e);
            finish(State.FAILED, processed, skipped[0], e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (paused) {
                KafkaReplay.resumeListeners(listeners);
            }
            running.set(false);
        }
    }

    private void finish(State state, Map<String, Long> processed, long skipped, String error) {
        status.set(new Status(state, status.get().startedAt(), Instant.now(), Map.copyOf(processed), skipped, error));
    }
}

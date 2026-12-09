package com.smartlogistics.search.infrastructure.elasticsearch;

import com.smartlogistics.search.config.SearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Alias'lari Kafka tuketicileri baslamadan ONCE hazirlar (yasam dongusu fazi Kafka container'larindan kucuktur):
 * aksi halde ilk olaylar olmayan alias'a yazilmaya calisirdi. Elasticsearch o anda hazir degilse acilis engellenmez;
 * periyodik "kendini onarma" eksik alias'lari sonradan kurar.
 */
@Component
class IndexInitializer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(IndexInitializer.class);

    private final IndexManager indexManager;
    private final SearchProperties properties;
    private volatile boolean running;

    IndexInitializer(IndexManager indexManager, SearchProperties properties) {
        this.indexManager = indexManager;
        this.properties = properties;
    }

    @Override
    public void start() {
        int attempts = properties.index().initAttempts();
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                indexManager.ensureAliases();
                break;
            } catch (RuntimeException e) {
                log.warn("Elasticsearch is not ready for index setup (attempt {}/{}): {}", attempt, attempts, e.toString());
                if (attempt == attempts) {
                    log.error("Starting without search indexes; they will be created as soon as Elasticsearch is reachable");
                    break;
                }
                try {
                    Thread.sleep(properties.index().initDelay().toMillis());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        running = true;
    }

    @Scheduled(initialDelayString = "${search.index.self-heal-interval:30s}", fixedDelayString = "${search.index.self-heal-interval:30s}")
    void selfHeal() {
        try {
            indexManager.ensureAliases();
        } catch (RuntimeException e) {
            log.debug("Index self-heal skipped: {}", e.toString());
        }
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return 0;
    }
}

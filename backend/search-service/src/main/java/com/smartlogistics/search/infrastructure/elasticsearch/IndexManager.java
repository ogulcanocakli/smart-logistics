package com.smartlogistics.search.infrastructure.elasticsearch;

import com.smartlogistics.search.config.SearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Fiziksel indeks ve alias yonetimi. Okuma/yazma {@code products|orders|shipments} alias'lari uzerindendir; yeniden
 * olusturma yeni bir fiziksel indeks kurar, doldurur ve alias'i atomik olarak ona tasir (kesintisiz).
 */
@Component
public class IndexManager {

    private static final Logger log = LoggerFactory.getLogger(IndexManager.class);

    private final ElasticsearchGateway es;
    private final SearchProperties properties;

    public IndexManager(ElasticsearchGateway es, SearchProperties properties) {
        this.es = es;
        this.properties = properties;
    }

    /** Yeni, bos bir fiziksel indeks olusturur ve adini dondurur (alias'a baglamaz). */
    public String createPhysicalIndex(IndexEntity entity) {
        String name = entity.newPhysicalName();
        es.createIndex(name, IndexDefinitions.body(entity, properties.index().shards(), properties.index().replicas()));
        log.info("Created index {}", name);
        return name;
    }

    /** Alias'i olmayan her tur icin bos indeks + alias kurar (ilk acilis). Mevcut alias'lara dokunmaz. */
    public void ensureAliases() {
        for (IndexEntity entity : IndexEntity.values()) {
            if (es.aliasIndices(entity.alias()).isEmpty()) {
                String index = createPhysicalIndex(entity);
                es.swapAlias(entity.alias(), List.of(), index);
                log.info("Alias {} -> {}", entity.alias(), index);
            }
        }
    }

    /**
     * Alias'lari yeni indekslere atomik olarak tasir ve ESKI fiziksel indeksleri siler.
     *
     * @param indices tur -> yeni (dolu ve yenilenmis) fiziksel indeks
     */
    public void swapAndCleanup(Map<IndexEntity, String> indices) {
        Map<IndexEntity, List<String>> old = new EnumMap<>(IndexEntity.class);
        for (Map.Entry<IndexEntity, String> e : indices.entrySet()) {
            List<String> previous = es.aliasIndices(e.getKey().alias());
            old.put(e.getKey(), previous);
            es.swapAlias(e.getKey().alias(), previous, e.getValue());
            log.info("Alias {} moved {} -> {}", e.getKey().alias(), previous, e.getValue());
        }
        old.values().stream().flatMap(List::stream).forEach(es::deleteIndex);
    }

    public void deleteQuietly(Iterable<String> physicalIndices) {
        for (String index : physicalIndices) {
            try {
                es.deleteIndex(index);
            } catch (RuntimeException e) {
                log.warn("Could not delete index {}: {}", index, e.toString());
            }
        }
    }

    /** Alias -> fiziksel indeks ve dokuman sayisi (yonetim goruntusu). */
    public Map<IndexEntity, IndexInfo> describe() {
        Map<IndexEntity, IndexInfo> result = new EnumMap<>(IndexEntity.class);
        for (IndexEntity entity : IndexEntity.values()) {
            List<String> indices = es.aliasIndices(entity.alias());
            result.put(entity, new IndexInfo(entity.alias(), indices, indices.isEmpty() ? 0 : es.count(entity.alias())));
        }
        return result;
    }

    public record IndexInfo(String alias, List<String> indices, long documents) {
    }
}

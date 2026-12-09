package com.smartlogistics.search.application.projection;

import com.smartlogistics.search.infrastructure.elasticsearch.ElasticsearchGateway;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * {@link ProjectionUpdate}'leri Elasticsearch'e toplu (bulk) scripted-upsert olarak yazar. Yazma hedefi cagirana aittir:
 * canli tuketiciler alias'a, yeniden olusturma yeni fiziksel indekslere yazar.
 */
@Component
public class ProjectionWriter {

    /** Kendi mapper'imiz: null alanlar ACIKCA yazilmalidir (urun tam goruntusunde barkod silinebilir). */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Urun: en yeni olay kazanir; daha eski olay etkisiz. */
    static final String LATEST_SCRIPT = "if (ctx._source.eventAt == null || params.at >= ctx._source.eventAt) { "
            + "for (def e : params.fields.entrySet()) { ctx._source[e.getKey()] = e.getValue(); } "
            + "ctx._source.eventAt = params.at; } else { ctx.op = 'none'; }";

    /** Siparis/sevkiyat: alanlar degismez olgulardir; durum yalnizca daha yuksek dereceye ilerler. */
    static final String RANKED_SCRIPT = "for (def e : params.fields.entrySet()) { ctx._source[e.getKey()] = e.getValue(); } "
            + "if (params.status != null && (ctx._source.statusRank == null || params.rank > ctx._source.statusRank)) { "
            + "ctx._source.status = params.status; ctx._source.statusRank = params.rank; } "
            + "if (ctx._source.eventAt == null || params.at > ctx._source.eventAt) { ctx._source.eventAt = params.at; }";

    private final ElasticsearchGateway es;

    public ProjectionWriter(ElasticsearchGateway es) {
        this.es = es;
    }

    /** Canli yazma: alias'lar uzerinden. */
    public void applyToAliases(List<ProjectionUpdate> updates) {
        apply(IndexEntity::alias, updates);
    }

    public void apply(Function<IndexEntity, String> target, List<ProjectionUpdate> updates) {
        if (updates.isEmpty()) {
            return;
        }
        es.bulk(toBulk(target, updates));
    }

    static String toBulk(Function<IndexEntity, String> target, List<ProjectionUpdate> updates) {
        StringBuilder ndjson = new StringBuilder();
        try {
            for (ProjectionUpdate u : updates) {
                Map<String, Object> action = Map.of("update", Map.of("_index", target.apply(u.entity()), "_id", u.id(),
                        "retry_on_conflict", 5));
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("fields", u.fields());
                params.put("at", u.at());
                Map<String, Object> upsert = new LinkedHashMap<>(u.fields());
                upsert.put("eventAt", u.at());
                if (!u.latestWins()) {
                    params.put("status", u.status());
                    params.put("rank", u.rank());
                    if (u.status() != null) {
                        upsert.put("status", u.status());
                        upsert.put("statusRank", u.rank());
                    }
                }
                Map<String, Object> script = Map.of("lang", "painless",
                        "source", u.latestWins() ? LATEST_SCRIPT : RANKED_SCRIPT, "params", params);
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("script", script);
                body.put("upsert", upsert);
                ndjson.append(MAPPER.writeValueAsString(action)).append('\n')
                        .append(MAPPER.writeValueAsString(body)).append('\n');
            }
        } catch (JacksonException e) {
            throw new IllegalStateException("Projection update could not be serialized", e);
        }
        return ndjson.toString();
    }
}

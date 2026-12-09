package com.smartlogistics.search.application.query;

import com.smartlogistics.search.infrastructure.elasticsearch.ElasticsearchGateway;
import com.smartlogistics.search.infrastructure.elasticsearch.IndexEntity;
import com.smartlogistics.search.presentation.response.OrderHit;
import com.smartlogistics.search.presentation.response.ProductHit;
import com.smartlogistics.search.presentation.response.ShipmentHit;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Arama sorgulari. Kullanici metni HER ZAMAN {@code match/term/prefix} sorgularina parametre olarak girer
 * ({@code query_string} kullanilmaz): sorgu soz dizimi enjeksiyonu mumkun degildir. Sonuc penceresi sinirlidir.
 */
@Service
public class SearchService {

    static final int MAX_SIZE = 100;
    static final int MAX_WINDOW = 10_000;
    static final int MAX_TEXT = 100;

    public record ProductQuery(String q, UUID categoryId, Boolean active, String unit, int page, int size) {
    }

    public record OrderQuery(String q, Set<String> statuses, UUID storeId, UUID warehouseId, UUID productId,
                             Instant from, Instant to, int page, int size) {
    }

    public record ShipmentQuery(String q, Set<String> statuses, UUID storeId, UUID warehouseId, UUID orderId,
                                Instant from, Instant to, int page, int size) {
    }

    private final ElasticsearchGateway es;
    private final JsonMapper mapper;

    public SearchService(ElasticsearchGateway es, JsonMapper mapper) {
        this.es = es;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ urun

    public SearchPage<ProductHit> products(ProductQuery query) {
        String q = text(query.q());
        List<Object> filter = new ArrayList<>();
        if (query.categoryId() != null) {
            filter.add(term("categoryId", query.categoryId().toString()));
        }
        if (query.active() != null) {
            filter.add(term("active", query.active()));
        }
        if (query.unit() != null && !query.unit().isBlank()) {
            filter.add(term("unit", query.unit().trim()));
        }
        List<Object> should = new ArrayList<>();
        if (q != null) {
            should.add(Map.of("match", Map.of("name", Map.of("query", q, "operator", "and", "fuzziness", "AUTO"))));
            should.add(Map.of("match_phrase_prefix", Map.of("name", Map.of("query", q, "boost", 2))));
            should.add(Map.of("term", Map.of("sku", Map.of("value", q, "boost", 8))));
            should.add(Map.of("prefix", Map.of("sku", Map.of("value", q, "boost", 4))));
            should.add(Map.of("term", Map.of("barcode", Map.of("value", q, "boost", 8))));
        }
        List<Object> sort = q == null ? List.of(Map.of("name.raw", "asc"))
                : List.of("_score", Map.of("name.raw", "asc"));
        return run(IndexEntity.PRODUCTS, bool(filter, should), sort, query.page(), query.size(), ProductHit.class);
    }

    // ------------------------------------------------------------------ siparis

    public SearchPage<OrderHit> orders(OrderQuery query) {
        String q = text(query.q());
        List<Object> filter = new ArrayList<>();
        addStatuses(filter, query.statuses());
        if (query.storeId() != null) {
            filter.add(term("storeId", query.storeId().toString()));
        }
        if (query.warehouseId() != null) {
            filter.add(term("warehouseId", query.warehouseId().toString()));
        }
        if (query.productId() != null) {
            filter.add(term("items.productId", query.productId().toString()));
        }
        addRange(filter, "createdAt", query.from(), query.to());
        List<Object> should = new ArrayList<>();
        if (q != null) {
            should.add(Map.of("term", Map.of("orderNumber", Map.of("value", q, "boost", 8))));
            should.add(Map.of("prefix", Map.of("orderNumber", Map.of("value", q, "boost", 4))));
            should.add(Map.of("term", Map.of("storeCode", Map.of("value", q, "boost", 2))));
            should.add(Map.of("match", Map.of("storeName", Map.of("query", q, "operator", "and"))));
        }
        Map<String, Object> newestFirst = Map.of("createdAt", Map.of("order", "desc", "missing", "_last"));
        return run(IndexEntity.ORDERS, bool(filter, should), List.of(newestFirst, Map.of("orderNumber", "desc")),
                query.page(), query.size(), OrderHit.class);
    }

    // ------------------------------------------------------------------ sevkiyat

    public SearchPage<ShipmentHit> shipments(ShipmentQuery query) {
        String q = text(query.q());
        List<Object> filter = new ArrayList<>();
        addStatuses(filter, query.statuses());
        if (query.storeId() != null) {
            filter.add(term("storeId", query.storeId().toString()));
        }
        if (query.warehouseId() != null) {
            filter.add(term("warehouseId", query.warehouseId().toString()));
        }
        if (query.orderId() != null) {
            filter.add(term("orderId", query.orderId().toString()));
        }
        addRange(filter, "createdAt", query.from(), query.to());
        List<Object> should = new ArrayList<>();
        if (q != null) {
            should.add(Map.of("term", Map.of("shipmentNumber", Map.of("value", q, "boost", 8))));
            should.add(Map.of("prefix", Map.of("shipmentNumber", Map.of("value", q, "boost", 4))));
            should.add(Map.of("term", Map.of("orderNumber", Map.of("value", q, "boost", 8))));
            should.add(Map.of("term", Map.of("vehiclePlate", Map.of("value", q, "boost", 6))));
            should.add(Map.of("match", Map.of("carrier", Map.of("query", q, "operator", "and"))));
        }
        Map<String, Object> newestFirst = Map.of("createdAt", Map.of("order", "desc", "missing", "_last"));
        return run(IndexEntity.SHIPMENTS, bool(filter, should), List.of(newestFirst, Map.of("shipmentNumber", "desc")),
                query.page(), query.size(), ShipmentHit.class);
    }

    // ------------------------------------------------------------------ ortak

    private <T> SearchPage<T> run(IndexEntity entity, Map<String, Object> query, List<Object> sort, int page, int size,
                                  Class<T> type) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE);
        }
        if ((long) (page + 1) * size > MAX_WINDOW) {
            throw new IllegalArgumentException("Results beyond the first " + MAX_WINDOW + " cannot be paged; refine the search");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("sort", sort);
        body.put("from", page * size);
        body.put("size", size);
        body.put("track_total_hits", true);
        body.put("_source", Map.of("excludes", List.of("eventAt", "statusRank")));
        try {
            JsonNode response = es.search(entity.alias(), mapper.writeValueAsString(body));
            long total = response.path("hits").path("total").path("value").asLong();
            List<T> content = new ArrayList<>();
            for (JsonNode hit : response.path("hits").path("hits")) {
                content.add(mapper.treeToValue(hit.path("_source"), type));
            }
            return new SearchPage<>(content, page, size, total, (int) Math.ceil(total / (double) size));
        } catch (JacksonException e) {
            throw new IllegalStateException("Search result could not be processed", e);
        }
    }

    /** bool sorgusu; should varsa en az biri eslesmeli (metin aramasi), yoksa yalnizca filtreler (tum kayitlar). */
    private static Map<String, Object> bool(List<Object> filter, List<Object> should) {
        Map<String, Object> bool = new LinkedHashMap<>();
        bool.put("filter", filter);
        if (!should.isEmpty()) {
            bool.put("should", should);
            bool.put("minimum_should_match", 1);
        }
        return Map.of("bool", bool);
    }

    private static Map<String, Object> term(String field, Object value) {
        return Map.of("term", Map.of(field, value));
    }

    private static void addStatuses(List<Object> filter, Set<String> statuses) {
        if (statuses != null && !statuses.isEmpty()) {
            filter.add(Map.of("terms", Map.of("status", List.copyOf(statuses))));
        }
    }

    private static void addRange(List<Object> filter, String field, Instant from, Instant to) {
        if (from != null || to != null) {
            Map<String, Object> range = new LinkedHashMap<>();
            if (from != null) {
                range.put("gte", from.toString());
            }
            if (to != null) {
                range.put("lte", to.toString());
            }
            filter.add(Map.of("range", Map.of(field, range)));
        }
    }

    /** Arama metni: kirpilmis, bos ise null, uzunlugu sinirli. */
    private static String text(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String trimmed = q.trim();
        if (trimmed.length() > MAX_TEXT) {
            throw new IllegalArgumentException("q must be at most " + MAX_TEXT + " characters");
        }
        return trimmed;
    }
}

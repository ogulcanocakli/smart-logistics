package com.smartlogistics.search.infrastructure.elasticsearch;

/**
 * Indeks ayarlari ve mapping'ler (kodda, surumlu). {@code dynamic: strict}: beklenmeyen bir alan yazilmaya calisilirsa
 * sessizce dinamik mapping uretmek yerine hata verir (mapping kaymasi gorunur olur).
 *
 * <p>Analiz: {@code sl_text} = standart tokenizer + kucuk harf + asciifolding (Turkce karakterler "istanbul"/"İstanbul"
 * aramasini ayni yapar). Anahtar alanlar {@code sl_keyword} normalizer'i ile buyuk/kucuk harf ve aksan duyarsizdir.
 * {@code eventAt}, olayin mikrosaniye zaman damgasidir (en yeni olay kazanir / siraya duyarsiz upsert icin).
 */
final class IndexDefinitions {

    private static final String SETTINGS = """
            "settings": {
              "number_of_shards": @SHARDS@,
              "number_of_replicas": @REPLICAS@,
              "analysis": {
                "analyzer": {"sl_text": {"type": "custom", "tokenizer": "standard", "filter": ["lowercase", "asciifolding"]}},
                "normalizer": {"sl_keyword": {"type": "custom", "filter": ["lowercase", "asciifolding"]}}
              }
            }""";

    private static final String PRODUCTS = """
            "mappings": {"dynamic": "strict", "properties": {
              "productId":  {"type": "keyword"},
              "sku":        {"type": "keyword", "normalizer": "sl_keyword"},
              "barcode":    {"type": "keyword", "normalizer": "sl_keyword"},
              "name":       {"type": "text", "analyzer": "sl_text", "fields": {"raw": {"type": "keyword", "normalizer": "sl_keyword"}}},
              "categoryId": {"type": "keyword"},
              "unit":       {"type": "keyword"},
              "active":     {"type": "boolean"},
              "eventAt":    {"type": "long"}
            }}""";

    private static final String ORDERS = """
            "mappings": {"dynamic": "strict", "properties": {
              "orderId":       {"type": "keyword"},
              "orderNumber":   {"type": "keyword", "normalizer": "sl_keyword"},
              "status":        {"type": "keyword"},
              "statusRank":    {"type": "integer"},
              "storeId":       {"type": "keyword"},
              "storeCode":     {"type": "keyword", "normalizer": "sl_keyword"},
              "storeName":     {"type": "text", "analyzer": "sl_text"},
              "storeCity":     {"type": "keyword", "normalizer": "sl_keyword"},
              "warehouseId":   {"type": "keyword"},
              "shipmentId":    {"type": "keyword"},
              "items":         {"properties": {"productId": {"type": "keyword"}, "quantity": {"type": "double"}, "unit": {"type": "keyword"}}},
              "itemCount":     {"type": "integer"},
              "totalQuantity": {"type": "double"},
              "reason":        {"type": "keyword", "ignore_above": 256},
              "createdAt":     {"type": "date"},
              "eventAt":       {"type": "long"}
            }}""";

    private static final String SHIPMENTS = """
            "mappings": {"dynamic": "strict", "properties": {
              "shipmentId":         {"type": "keyword"},
              "shipmentNumber":     {"type": "keyword", "normalizer": "sl_keyword"},
              "orderId":            {"type": "keyword"},
              "orderNumber":        {"type": "keyword", "normalizer": "sl_keyword"},
              "warehouseId":        {"type": "keyword"},
              "storeId":            {"type": "keyword"},
              "status":             {"type": "keyword"},
              "statusRank":         {"type": "integer"},
              "carrier":            {"type": "text", "analyzer": "sl_text", "fields": {"raw": {"type": "keyword", "normalizer": "sl_keyword"}}},
              "vehiclePlate":       {"type": "keyword", "normalizer": "sl_keyword"},
              "packageCount":       {"type": "integer"},
              "receivedBy":         {"type": "keyword", "ignore_above": 256},
              "cancellationReason": {"type": "keyword", "ignore_above": 256},
              "createdAt":          {"type": "date"},
              "dispatchedAt":       {"type": "date"},
              "deliveredAt":        {"type": "date"},
              "eventAt":            {"type": "long"}
            }}""";

    private IndexDefinitions() {
    }

    static String body(IndexEntity entity, int shards, int replicas) {
        String mappings = switch (entity) {
            case PRODUCTS -> PRODUCTS;
            case ORDERS -> ORDERS;
            case SHIPMENTS -> SHIPMENTS;
        };
        return "{" + SETTINGS.replace("@SHARDS@", String.valueOf(shards)).replace("@REPLICAS@", String.valueOf(replicas))
                + "," + mappings + "}";
    }
}

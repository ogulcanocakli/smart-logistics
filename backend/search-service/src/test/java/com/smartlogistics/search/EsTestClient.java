package com.smartlogistics.search;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Testlerde dogrudan Elasticsearch'e konusan yardimci (uygulamanin kendi gateway'ine takilmadan dogrulama/temizlik). */
public final class EsTestClient {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private EsTestClient() {
    }

    public static String call(String method, String path, String body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://"
                            + AbstractIntegrationTest.ELASTICSEARCH.getHttpHostAddress() + path))
                    .header("Content-Type", "application/json");
            request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public static void refresh() {
        for (String alias : List.of("products", "orders", "shipments")) {
            call("POST", "/" + alias + "/_refresh", null);
        }
    }

    /** Alias'larin hedefindeki tum dokumanlari siler (testler arasi izolasyon). */
    public static void clearAll() {
        for (String alias : List.of("products", "orders", "shipments")) {
            call("POST", "/" + alias + "/_delete_by_query?refresh=true&conflicts=proceed", "{\"query\":{\"match_all\":{}}}");
        }
    }

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Verilen alias'ta id ile dokumani (varsa) {@code _source} olarak dondurur; yoksa null. */
    public static JsonNode source(String alias, String id) {
        call("POST", "/" + alias + "/_refresh", null);
        JsonNode response = MAPPER.readTree(call("POST", "/" + alias + "/_search",
                "{\"query\":{\"ids\":{\"values\":[\"" + id + "\"]}}}"));
        JsonNode hits = response.path("hits").path("hits");
        return hits.isEmpty() ? null : hits.get(0).path("_source");
    }

    public static long count(String alias) {
        call("POST", "/" + alias + "/_refresh", null);
        String response = call("GET", "/" + alias + "/_count", null);
        int i = response.indexOf("\"count\":") + 8;
        return Long.parseLong(response.substring(i, response.indexOf(',', i)));
    }
}

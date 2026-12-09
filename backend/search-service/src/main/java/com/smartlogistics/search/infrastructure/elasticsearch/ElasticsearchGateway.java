package com.smartlogistics.search.infrastructure.elasticsearch;

import com.smartlogistics.search.config.SearchProperties;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Elasticsearch REST API'sine ince bir sarmalayici. Resmi istemci yerine Spring {@link RestClient} kullanilir: gereken
 * cagrilar az (bulk, search, alias, index) ve istek/yanit govdeleri dogrudan gorulebilir. Elasticsearch erisilemezse
 * veya hata donerse {@link SearchUnavailableException} firlatilir.
 */
@Component
public class ElasticsearchGateway {

    private final RestClient http;
    private final JsonMapper mapper;

    public ElasticsearchGateway(SearchProperties properties, JsonMapper mapper) {
        SearchProperties.Elasticsearch es = properties.elasticsearch();
        HttpClient client = HttpClient.newBuilder().connectTimeout(es.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(es.readTimeout());
        RestClient.Builder builder = RestClient.builder().baseUrl(es.uri()).requestFactory(factory);
        if (es.username() != null && !es.username().isBlank()) {
            builder.defaultHeaders(h -> h.setBasicAuth(es.username(), es.password() == null ? "" : es.password()));
        }
        this.http = builder.build();
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ genel

    JsonNode call(HttpMethod method, String path, String body, MediaType contentType) {
        try {
            RestClient.RequestBodySpec request = http.method(method).uri(path);
            if (body != null) {
                // Acikca UTF-8 BAYT: String govde, charset'siz icerik turlerinde (application/x-ndjson) ISO-8859-1 ile
                // kodlanir ve Turkce karakterleri bozar.
                request.contentType(contentType).body(body.getBytes(StandardCharsets.UTF_8));
            }
            byte[] bytes = request.retrieve().body(byte[].class);
            String response = bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
            return response == null || response.isBlank() ? mapper.createObjectNode() : mapper.readTree(response);
        } catch (RestClientResponseException e) {
            throw new SearchUnavailableException(e.getStatusCode().value(),
                    "Elasticsearch " + method + " " + path + " failed: "
                            + abbreviate(new String(e.getResponseBodyAsByteArray(), StandardCharsets.UTF_8)));
        } catch (ResourceAccessException e) {
            throw new SearchUnavailableException("Elasticsearch is not reachable: " + e.getMessage(), e);
        } catch (JacksonException e) {
            throw new SearchUnavailableException("Elasticsearch returned an unreadable response", e);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String t = text.replaceAll("\\s+", " ");
        return t.length() > 400 ? t.substring(0, 400) + "..." : t;
    }

    private JsonNode json(HttpMethod method, String path, String body) {
        return call(method, path, body, MediaType.APPLICATION_JSON);
    }

    // ------------------------------------------------------------------ indeks / alias

    public void createIndex(String name, String settingsAndMappings) {
        json(HttpMethod.PUT, "/" + name, settingsAndMappings);
    }

    public void deleteIndex(String name) {
        try {
            json(HttpMethod.DELETE, "/" + name, null);
        } catch (SearchUnavailableException e) {
            if (e.status() != 404) {
                throw e;
            }
        }
    }

    /** Alias'in isaret ettigi fiziksel indeksler; alias yoksa bos liste. */
    public List<String> aliasIndices(String alias) {
        try {
            JsonNode response = json(HttpMethod.GET, "/_alias/" + alias, null);
            List<String> names = new ArrayList<>();
            response.propertyNames().forEach(names::add);
            return names;
        } catch (SearchUnavailableException e) {
            if (e.status() == 404) {
                return List.of();
            }
            throw e;
        }
    }

    /** Alias'i ATOMIK olarak yeni indekse tasir (eski indekslerden kaldirir). */
    public void swapAlias(String alias, List<String> oldIndices, String newIndex) {
        List<String> actions = new ArrayList<>();
        for (String old : oldIndices) {
            actions.add("{\"remove\":{\"index\":\"" + old + "\",\"alias\":\"" + alias + "\"}}");
        }
        actions.add("{\"add\":{\"index\":\"" + newIndex + "\",\"alias\":\"" + alias + "\"}}");
        json(HttpMethod.POST, "/_aliases", "{\"actions\":[" + String.join(",", actions) + "]}");
    }

    public void refresh(String indexOrAlias) {
        json(HttpMethod.POST, "/" + indexOrAlias + "/_refresh", null);
    }

    public long count(String indexOrAlias) {
        return json(HttpMethod.GET, "/" + indexOrAlias + "/_count", null).path("count").asLong();
    }

    public JsonNode health() {
        return json(HttpMethod.GET, "/_cluster/health", null);
    }

    // ------------------------------------------------------------------ yazma / arama

    /** NDJSON bulk; herhangi bir oge basarisizsa istisna firlatir (Kafka tuketicisi yeniden dener, sonra DLT). */
    public void bulk(String ndjson) {
        JsonNode response = call(HttpMethod.POST, "/_bulk", ndjson, MediaType.parseMediaType("application/x-ndjson"));
        if (response.path("errors").asBoolean(false)) {
            for (JsonNode item : response.path("items")) {
                JsonNode result = item.properties().iterator().next().getValue();
                if (result.path("status").asInt() >= 300) {
                    throw new SearchUnavailableException(result.path("status").asInt(),
                            "Bulk item failed: " + abbreviate(result.path("error").toString()));
                }
            }
        }
    }

    public JsonNode search(String indexOrAlias, String body) {
        return json(HttpMethod.POST, "/" + indexOrAlias + "/_search", body);
    }
}

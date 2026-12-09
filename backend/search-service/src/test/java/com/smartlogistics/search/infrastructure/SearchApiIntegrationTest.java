package com.smartlogistics.search.infrastructure;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.messaging.DirectEventProcessing;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventSerializer;
import com.smartlogistics.search.AbstractIntegrationTest;
import com.smartlogistics.search.EsTestClient;
import com.smartlogistics.search.TestEvents;
import com.smartlogistics.search.application.projection.ProjectionHandlers;
import com.smartlogistics.search.application.projection.ProjectionWriter;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.testing.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class SearchApiIntegrationTest extends AbstractIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired ProjectionWriter writer;

    private final EventDispatcher dispatcher = new EventDispatcher(new EventSerializer(), new DirectEventProcessing());

    private void apply(EventEnvelope<?> envelope) {
        dispatcher.dispatch("test", TestEvents.json(envelope), ProjectionHandlers.create(writer::applyToAliases));
    }

    @BeforeEach
    void clean() {
        EsTestClient.clearAll();
    }

    private void indexed() {
        EsTestClient.refresh();
    }

    // ------------------------------------------------------------------ urun

    @Test
    void productsAreFoundByNamePrefixTypoSkuAndBarcodeCaseAndAccentInsensitively() throws Exception {
        UUID laptop = UUID.randomUUID(), canta = UUID.randomUUID(), mouse = UUID.randomUUID();
        apply(TestEvents.productCreated(laptop, "LAP-001", "8690000000017", "Gaming Laptop 15", null, T0));
        apply(TestEvents.productCreated(canta, "BAG-007", null, "Deri Çanta", null, T0));
        apply(TestEvents.productCreated(mouse, "MOU-100", "8690000000024", "Wireless Mouse", null, T0));
        indexed();

        search("/api/v1/search/products", "q", "gaming laptop").andExpect(jsonPath("$.content[0].productId").value(laptop.toString()));
        search("/api/v1/search/products", "q", "lapt").andExpect(jsonPath("$.content[0].productId").value(laptop.toString()));
        search("/api/v1/search/products", "q", "laptpo").andExpect(jsonPath("$.content[0].productId").value(laptop.toString()));
        search("/api/v1/search/products", "q", "canta").andExpect(jsonPath("$.content[0].productId").value(canta.toString()))
                .andExpect(jsonPath("$.content[0].name").value("Deri Çanta")); // UTF-8 gidis-donus bozulmaz
        search("/api/v1/search/products", "q", "ÇANTA").andExpect(jsonPath("$.content[0].productId").value(canta.toString()));
        search("/api/v1/search/products", "q", "lap-001").andExpect(jsonPath("$.content[0].productId").value(laptop.toString()));
        search("/api/v1/search/products", "q", "MOU").andExpect(jsonPath("$.content[0].productId").value(mouse.toString()));
        search("/api/v1/search/products", "q", "8690000000024").andExpect(jsonPath("$.content[0].productId").value(mouse.toString()));
        search("/api/v1/search/products", "q", "no-such-thing").andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void productFiltersAndSortingWorkWithoutAQuery() throws Exception {
        UUID cat = UUID.randomUUID();
        apply(TestEvents.productCreated(UUID.randomUUID(), "B-2", null, "Banana", cat, T0));
        apply(TestEvents.productCreated(UUID.randomUUID(), "A-1", null, "Apple", cat, T0));
        UUID inactive = UUID.randomUUID();
        apply(TestEvents.productCreated(inactive, "C-3", null, "Cherry", cat, T0));
        apply(TestEvents.productDeactivated(inactive, "C-3", T0.plusSeconds(1)));
        apply(TestEvents.productCreated(UUID.randomUUID(), "D-4", null, "Date", UUID.randomUUID(), T0));
        indexed();

        search("/api/v1/search/products", "categoryId", cat.toString()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].name", contains("Apple", "Banana", "Cherry")));
        search("/api/v1/search/products", "categoryId", cat.toString(), "active", "false")
                .andExpect(jsonPath("$.content[*].name", contains("Cherry")));
        search("/api/v1/search/products", "unit", "PIECE").andExpect(jsonPath("$.totalElements").value(4));
        search("/api/v1/search/products", "unit", "KG").andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void searchTextIsNeverInterpretedAsQuerySyntax() throws Exception {
        apply(TestEvents.productCreated(UUID.randomUUID(), "S-1", null, "Plain Product", null, T0));
        indexed();

        // query_string olsaydi "*" her seyi, "name:Plain" alan sorgusunu calistirirdi
        search("/api/v1/search/products", "q", "*").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        search("/api/v1/search/products", "q", "name:Plain OR sku:S-1").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        search("/api/v1/search/products", "q", "\"unterminated ( [ {").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ siparis

    private UUID order(String number, UUID store, UUID wh, UUID product, Instant at, String status) {
        UUID id = UUID.randomUUID();
        apply(TestEvents.orderCreated(id, number, store, wh, product, "3", at));
        if (!"RESERVING_STOCK".equals(status)) {
            apply(TestEvents.orderConfirmed(id, number, store, wh, "Kadikoy Magaza", at.plusSeconds(1)));
        }
        if ("FAILED".equals(status)) {
            apply(TestEvents.orderFailed(id, number, store, at.plusSeconds(2)));
        }
        return id;
    }

    @Test
    void ordersAreSearchableByNumberStatusStoreWarehouseProductAndDate() throws Exception {
        UUID storeA = UUID.randomUUID(), storeB = UUID.randomUUID(), wh1 = UUID.randomUUID(), wh2 = UUID.randomUUID();
        UUID p1 = UUID.randomUUID(), p2 = UUID.randomUUID();
        UUID o1 = order("ORD-2026-001", storeA, wh1, p1, T0, "CONFIRMED");
        UUID o2 = order("ORD-2026-002", storeA, wh2, p2, T0.plusSeconds(3600), "FAILED");
        UUID o3 = order("ORD-2026-003", storeB, wh1, p1, T0.plusSeconds(7200), "RESERVING_STOCK");
        indexed();

        search("/api/v1/search/orders", "q", "ORD-2026-002").andExpect(jsonPath("$.content[0].orderId").value(o2.toString()));
        search("/api/v1/search/orders", "q", "ord-2026-00").andExpect(jsonPath("$.totalElements").value(3));
        search("/api/v1/search/orders", "status", "FAILED").andExpect(jsonPath("$.content[*].orderId", contains(o2.toString())));
        search("/api/v1/search/orders", "status", "FAILED", "status", "CONFIRMED")
                .andExpect(jsonPath("$.content[*].orderId", containsInAnyOrder(o1.toString(), o2.toString())));
        search("/api/v1/search/orders", "storeId", storeB.toString()).andExpect(jsonPath("$.content[*].orderId", contains(o3.toString())));
        search("/api/v1/search/orders", "warehouseId", wh1.toString()).andExpect(jsonPath("$.totalElements").value(2));
        search("/api/v1/search/orders", "productId", p2.toString()).andExpect(jsonPath("$.content[*].orderId", contains(o2.toString())));
        search("/api/v1/search/orders", "from", T0.plusSeconds(1800).toString(), "to", T0.plusSeconds(5400).toString())
                .andExpect(jsonPath("$.content[*].orderId", contains(o2.toString())));
        search("/api/v1/search/orders", "q", "Kadikoy").andExpect(jsonPath("$.totalElements").value(2));
        // yeniden eskiye dogru
        search("/api/v1/search/orders").andExpect(jsonPath("$.content[*].orderId", contains(o3.toString(), o2.toString(), o1.toString())));
        search("/api/v1/search/orders", "q", "ORD-2026-002").andExpect(jsonPath("$.content[0].reason").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.content[0].status").value("FAILED")).andExpect(jsonPath("$.content[0].statusRank").doesNotExist())
                .andExpect(jsonPath("$.content[0].eventAt").doesNotExist());
    }

    // ------------------------------------------------------------------ sevkiyat

    @Test
    void shipmentsAreSearchableByNumberPlateCarrierStatusAndOrder() throws Exception {
        UUID store = UUID.randomUUID(), wh = UUID.randomUUID();
        UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID(), o1 = UUID.randomUUID(), o2 = UUID.randomUUID();
        apply(TestEvents.shipmentCreated(s1, "SHP-001", o1, "ORD-9001", wh, store, T0));
        apply(TestEvents.shipmentDispatched(s1, o1, "Blue Express Cargo", "34 ABC 123", T0.plusSeconds(10)));
        apply(TestEvents.shipmentCreated(s2, "SHP-002", o2, "ORD-9002", wh, store, T0.plusSeconds(100)));
        indexed();

        search("/api/v1/search/shipments", "q", "SHP-001").andExpect(jsonPath("$.content[0].shipmentId").value(s1.toString()));
        search("/api/v1/search/shipments", "q", "34 abc 123").andExpect(jsonPath("$.content[0].shipmentId").value(s1.toString()));
        search("/api/v1/search/shipments", "q", "express").andExpect(jsonPath("$.content[0].shipmentId").value(s1.toString()));
        search("/api/v1/search/shipments", "q", "ORD-9002").andExpect(jsonPath("$.content[0].shipmentId").value(s2.toString()));
        search("/api/v1/search/shipments", "status", "DISPATCHED").andExpect(jsonPath("$.content[*].shipmentId", contains(s1.toString())));
        search("/api/v1/search/shipments", "orderId", o2.toString()).andExpect(jsonPath("$.content[*].shipmentId", contains(s2.toString())));
        search("/api/v1/search/shipments", "warehouseId", wh.toString()).andExpect(jsonPath("$.totalElements").value(2));
    }

    // ------------------------------------------------------------------ sayfalama ve dogrulama

    @Test
    void paginationAndInputValidation() throws Exception {
        for (int i = 0; i < 5; i++) {
            apply(TestEvents.productCreated(UUID.randomUUID(), "P-" + i, null, "Item " + i, null, T0));
        }
        indexed();

        search("/api/v1/search/products", "size", "2", "page", "1").andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(5)).andExpect(jsonPath("$.totalPages").value(3));
        search("/api/v1/search/products", "size", "2", "page", "9").andExpect(jsonPath("$.content", empty()));
        search("/api/v1/search/products", "size", "0").andExpect(status().isBadRequest());
        search("/api/v1/search/products", "size", "101").andExpect(status().isBadRequest());
        search("/api/v1/search/products", "page", "-1").andExpect(status().isBadRequest());
        search("/api/v1/search/products", "page", "200", "size", "100").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("cannot be paged")));
        search("/api/v1/search/products", "q", "x".repeat(101)).andExpect(status().isBadRequest());
        search("/api/v1/search/products", "categoryId", "not-a-uuid").andExpect(status().isBadRequest());
        search("/api/v1/search/orders", "from", "yesterday").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ magaza kapsami

    private String scoped(UUID store) {
        return TestTokens.bearer(TestTokens.forStore(store, Permissions.SEARCH_READ));
    }

    @Test
    void aStoreOperatorOnlyFindsTheirOwnStoresOrdersAndShipments() throws Exception {
        UUID storeA = UUID.randomUUID(), storeB = UUID.randomUUID(), wh = UUID.randomUUID(), p = UUID.randomUUID();
        UUID orderA = order("ORD-A-1", storeA, wh, p, T0, "CONFIRMED");
        UUID orderB = order("ORD-B-1", storeB, wh, p, T0, "CONFIRMED");
        UUID shipA = UUID.randomUUID(), shipB = UUID.randomUUID();
        apply(TestEvents.shipmentCreated(shipA, "SHP-A", orderA, "ORD-A-1", wh, storeA, T0));
        apply(TestEvents.shipmentCreated(shipB, "SHP-B", orderB, "ORD-B-1", wh, storeB, T0));
        UUID orphan = UUID.randomUUID();
        apply(TestEvents.shipmentCreated(orphan, "SHP-OLD", UUID.randomUUID(), null, wh, null, T0)); // magazasi bilinmeyen
        indexed();

        mvc.perform(get("/api/v1/search/orders").header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(jsonPath("$.content[*].orderId", contains(orderA.toString())));
        // bilinen baska bir numarayla bile baska magazanin siparisi bulunamaz
        mvc.perform(get("/api/v1/search/orders").param("q", "ORD-B-1").header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/search/orders").param("storeId", storeB.toString()).header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/search/orders").param("storeId", storeA.toString()).header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(get("/api/v1/search/shipments").header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(jsonPath("$.content[*].shipmentId", contains(shipA.toString())));
        mvc.perform(get("/api/v1/search/shipments").param("q", "SHP-OLD").header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/search/shipments").param("storeId", storeB.toString()).header(HttpHeaders.AUTHORIZATION, scoped(storeA)))
                .andExpect(status().isForbidden());

        // magazasiz kullanici (yonetici) hepsini gorur
        search("/api/v1/search/orders").andExpect(jsonPath("$.totalElements").value(2));
        search("/api/v1/search/shipments").andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void aMalformedStoreClaimSeesNothing() throws Exception {
        UUID store = UUID.randomUUID();
        order("ORD-C-1", store, UUID.randomUUID(), UUID.randomUUID(), T0, "CONFIRMED");
        indexed();
        String broken = TestTokens.bearer(TestTokens.builder().permissions(java.util.List.of(Permissions.SEARCH_READ))
                .rawClaim("storeId", "not-a-uuid").build());

        mvc.perform(get("/api/v1/search/orders").header(HttpHeaders.AUTHORIZATION, broken))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    // ------------------------------------------------------------------ yardimci

    private org.springframework.test.web.servlet.ResultActions search(String path, String... params) throws Exception {
        var request = get(path);
        for (int i = 0; i + 1 < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }
}

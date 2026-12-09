package com.smartlogistics.reporting.infrastructure;

import com.smartlogistics.events.EventEnvelope;
import com.smartlogistics.messaging.EventDispatcher;
import com.smartlogistics.messaging.EventHandlers;
import com.smartlogistics.reporting.AbstractIntegrationTest;
import com.smartlogistics.reporting.TestEvents;
import com.smartlogistics.reporting.application.projection.ReportingHandlers;
import com.smartlogistics.reporting.infrastructure.persistence.ReadModelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class ReportApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired EventDispatcher dispatcher;
    @Autowired ReadModelRepository repository;

    private EventHandlers handlers;

    @BeforeEach
    void clean() {
        repository.clearAll("reporting");
        handlers = ReportingHandlers.create(repository);
    }

    private void deliver(EventEnvelope<?> envelope) {
        dispatcher.dispatch("reporting.projection", TestEvents.json(envelope), handlers);
    }

    private static Instant daysAgo(int days, int hour) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(days).atTime(hour, 0).toInstant(ZoneOffset.UTC);
    }

    private ResultActions api(String path, String... params) throws Exception {
        var request = get(path);
        for (int i = 0; i + 1 < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    // ------------------------------------------------------------------ bos veri

    @Test
    void anEmptyReadModelYieldsZerosAndNoDataAsOf() throws Exception {
        api("/api/v1/reports/dashboard").andExpect(status().isOk()).andExpect(jsonPath("$.orders.total").value(0))
                .andExpect(jsonPath("$.shipments.total").value(0)).andExpect(jsonPath("$.shipments.avgHoursToDispatch").doesNotExist())
                .andExpect(jsonPath("$.stock.warehouses").value(0)).andExpect(jsonPath("$.stock.onHand").value(0))
                .andExpect(jsonPath("$.dataAsOf").doesNotExist()).andExpect(jsonPath("$.rebuilding").value(false));
        api("/api/v1/reports/stock/warehouses").andExpect(jsonPath("$", hasSize(0)));
        api("/api/v1/reports/shipments/performance").andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.deliveryRate").doesNotExist());
    }

    // ------------------------------------------------------------------ siparis raporlari

    @Test
    void theOrderStatusDistributionAndDashboardCountEveryOrder() throws Exception {
        UUID store = UUID.randomUUID(), wh = UUID.randomUUID(), shipment = UUID.randomUUID();
        Instant recent = Instant.now().minus(Duration.ofHours(2));
        UUID delivered = UUID.randomUUID(), failed = UUID.randomUUID(), cancelled = UUID.randomUUID(), open = UUID.randomUUID();
        deliver(TestEvents.orderCreated(delivered, "ORD-1", store, wh, "2", recent));
        deliver(TestEvents.orderDelivered(delivered, "ORD-1", shipment, store, recent.plusSeconds(600)));
        deliver(TestEvents.orderCreated(failed, "ORD-2", store, wh, "2", recent));
        deliver(TestEvents.orderFailed(failed, "ORD-2", store, recent.plusSeconds(5)));
        deliver(TestEvents.orderCreated(cancelled, "ORD-3", store, wh, "2", recent));
        deliver(TestEvents.orderCancelled(cancelled, "ORD-3", store, recent.plusSeconds(8)));
        deliver(TestEvents.orderCreated(open, "ORD-4", store, wh, "2", recent));
        deliver(TestEvents.orderConfirmed(open, "ORD-4", store, wh, recent.plusSeconds(2)));
        UUID old = UUID.randomUUID();
        deliver(TestEvents.orderCreated(old, "ORD-OLD", store, wh, "2", Instant.now().minus(Duration.ofDays(5))));

        api("/api/v1/reports/orders/status").andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.byStatus.DELIVERED").value(1)).andExpect(jsonPath("$.byStatus.FAILED").value(1))
                .andExpect(jsonPath("$.byStatus.CANCELLED").value(1)).andExpect(jsonPath("$.byStatus.CONFIRMED").value(1))
                .andExpect(jsonPath("$.byStatus.RESERVING_STOCK").value(1));
        api("/api/v1/reports/dashboard").andExpect(jsonPath("$.orders.total").value(5))
                .andExpect(jsonPath("$.orders.last24Hours.created").value(4))
                .andExpect(jsonPath("$.orders.last24Hours.delivered").value(1))
                .andExpect(jsonPath("$.orders.last24Hours.failed").value(1))
                .andExpect(jsonPath("$.orders.last24Hours.cancelled").value(1))
                .andExpect(jsonPath("$.dataAsOf").isNotEmpty());
    }

    @Test
    void dailyOrderMetricsBucketByUtcDayAndFillEmptyDaysWithZeros() throws Exception {
        UUID store = UUID.randomUUID(), wh = UUID.randomUUID(), shipment = UUID.randomUUID();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        // 3 gun once: iki siparis olustu; biri o gun teslim edildi, digeri basarisiz
        deliver(TestEvents.orderCreated(a, "ORD-A", store, wh, "1", daysAgo(3, 9)));
        deliver(TestEvents.orderCreated(b, "ORD-B", store, wh, "1", daysAgo(3, 15)));
        deliver(TestEvents.orderDelivered(a, "ORD-A", shipment, store, daysAgo(3, 18)));
        deliver(TestEvents.orderFailed(b, "ORD-B", store, daysAgo(3, 16)));
        // dun: bir siparis olustu ve ertesi gun degil o gun iptal edildi
        deliver(TestEvents.orderCreated(c, "ORD-C", store, wh, "1", daysAgo(1, 10)));
        deliver(TestEvents.orderCancelled(c, "ORD-C", store, daysAgo(1, 11)));

        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        api("/api/v1/reports/orders/daily", "from", today.minusDays(4).toString(), "to", today.toString())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].day").value(today.minusDays(4).toString()))
                .andExpect(jsonPath("$[0].created").value(0))
                .andExpect(jsonPath("$[1].day").value(today.minusDays(3).toString()))
                .andExpect(jsonPath("$[1].created").value(2)).andExpect(jsonPath("$[1].delivered").value(1))
                .andExpect(jsonPath("$[1].failed").value(1)).andExpect(jsonPath("$[1].cancelled").value(0))
                .andExpect(jsonPath("$[2].created").value(0))
                .andExpect(jsonPath("$[3].created").value(1)).andExpect(jsonPath("$[3].cancelled").value(1))
                .andExpect(jsonPath("$[4].day").value(today.toString())).andExpect(jsonPath("$[4].created").value(0));
    }

    @Test
    void dateRangesAreValidatedAndDefaultToTheLastThirtyDays() throws Exception {
        api("/api/v1/reports/orders/daily").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(30)));
        api("/api/v1/reports/orders/daily", "from", "2026-12-05", "to", "2026-12-01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("from must not be after to")));
        api("/api/v1/reports/orders/daily", "from", "2024-01-01", "to", "2026-12-01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("366")));
        api("/api/v1/reports/orders/daily", "from", "yesterday").andExpect(status().isBadRequest());
        api("/api/v1/reports/shipments/performance", "from", "2026-13-40").andExpect(status().isBadRequest());
        api("/api/v1/reports/orders/daily", "from", LocalDate.now(ZoneOffset.UTC).minusDays(365).toString(),
                "to", LocalDate.now(ZoneOffset.UTC).toString()).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(366)));
    }

    // ------------------------------------------------------------------ stok

    @Test
    void warehouseStockSummarizesOnHandReservedAndAvailable() throws Exception {
        UUID whA = UUID.randomUUID(), whB = UUID.randomUUID(), p1 = UUID.randomUUID(), p2 = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        Instant t = Instant.now().minusSeconds(3600);
        deliver(TestEvents.warehouseCreated(whA, "WH-A", "Istanbul DC", "Istanbul", t));
        deliver(TestEvents.warehouseCreated(whB, "WH-B", "Ankara DC", "Ankara", t));
        deliver(TestEvents.stockAdjusted(whA, p1, "100", t));
        deliver(TestEvents.stockAdjusted(whA, p2, "50", t));
        deliver(TestEvents.stockAdjusted(whB, p1, "30", t));
        deliver(TestEvents.reserved(order, whA, p1, "40", t.plusSeconds(1)));
        deliver(TestEvents.stockAdjusted(whA, p2, "-5", t.plusSeconds(2)));

        api("/api/v1/reports/stock/warehouses").andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].code").value("WH-A")).andExpect(jsonPath("$[0].name").value("Istanbul DC"))
                .andExpect(jsonPath("$[0].skuCount").value(2)).andExpect(jsonPath("$[0].onHand").value(145))
                .andExpect(jsonPath("$[0].reserved").value(40)).andExpect(jsonPath("$[0].available").value(105))
                .andExpect(jsonPath("$[1].code").value("WH-B")).andExpect(jsonPath("$[1].onHand").value(30))
                .andExpect(jsonPath("$[1].available").value(30));
        api("/api/v1/reports/dashboard").andExpect(jsonPath("$.stock.warehouses").value(2))
                .andExpect(jsonPath("$.stock.onHand").value(175)).andExpect(jsonPath("$.stock.reserved").value(40))
                .andExpect(jsonPath("$.stock.available").value(135));
    }

    // ------------------------------------------------------------------ sevkiyat performansi

    @Test
    void shipmentPerformanceComputesRatesAveragesAndCarrierBreakdown() throws Exception {
        UUID wh = UUID.randomUUID(), store = UUID.randomUUID();
        Instant base = Instant.now().minus(Duration.ofDays(2));
        // s1: 2 saatte sevk, 4 saat yolda -> teslim; s2: 4 saatte sevk, 8 saat yolda -> teslim; s3: sevk edildi, yolda; s4: yeni
        UUID s1 = ship("SHP-1", wh, store, "Blue Cargo", base, 2, 4);
        UUID s2 = ship("SHP-2", wh, store, "Blue Cargo", base, 4, 8);
        UUID s3 = UUID.randomUUID(), o3 = UUID.randomUUID();
        deliver(TestEvents.shipmentCreated(s3, "SHP-3", o3, wh, store, base));
        deliver(TestEvents.shipmentDispatched(s3, o3, "Red Express", base.plus(Duration.ofHours(6))));
        deliver(TestEvents.shipmentCreated(UUID.randomUUID(), "SHP-4", UUID.randomUUID(), wh, store, base));

        api("/api/v1/reports/shipments/performance").andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.delivered").value(2)).andExpect(jsonPath("$.deliveryRate").value(0.5))
                .andExpect(jsonPath("$.avgHoursToDispatch").value(4.0)) // (2 + 4 + 6) / 3
                .andExpect(jsonPath("$.avgHoursInTransit").value(6.0)) // (4 + 8) / 2
                .andExpect(jsonPath("$.carriers", hasSize(2))).andExpect(jsonPath("$.carriers[0].carrier").value("Blue Cargo"))
                .andExpect(jsonPath("$.carriers[0].shipments").value(2)).andExpect(jsonPath("$.carriers[0].delivered").value(2))
                .andExpect(jsonPath("$.carriers[1].carrier").value("Red Express")).andExpect(jsonPath("$.carriers[1].delivered").value(0));
        api("/api/v1/reports/dashboard").andExpect(jsonPath("$.shipments.total").value(4))
                .andExpect(jsonPath("$.shipments.byStatus.DELIVERED").value(2))
                .andExpect(jsonPath("$.shipments.byStatus.DISPATCHED").value(1))
                .andExpect(jsonPath("$.shipments.byStatus.CREATED").value(1));
        // aralik disi: hicbiri secilmez
        api("/api/v1/reports/shipments/performance", "from", LocalDate.now(ZoneOffset.UTC).minusDays(20).toString(),
                "to", LocalDate.now(ZoneOffset.UTC).minusDays(10).toString()).andExpect(jsonPath("$.total").value(0));
    }

    private UUID ship(String number, UUID wh, UUID store, String carrier, Instant created, int hoursToDispatch, int hoursInTransit) {
        UUID shipment = UUID.randomUUID(), order = UUID.randomUUID();
        Instant dispatched = created.plus(Duration.ofHours(hoursToDispatch));
        deliver(TestEvents.shipmentCreated(shipment, number, order, wh, store, created));
        deliver(TestEvents.shipmentDispatched(shipment, order, carrier, dispatched));
        deliver(TestEvents.shipmentDelivered(shipment, order, dispatched.plus(Duration.ofHours(hoursInTransit))));
        return shipment;
    }
}

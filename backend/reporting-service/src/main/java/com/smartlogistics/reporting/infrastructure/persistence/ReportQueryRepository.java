package com.smartlogistics.reporting.infrastructure.persistence;

import com.smartlogistics.reporting.application.query.ReportModels.CarrierStats;
import com.smartlogistics.reporting.application.query.ReportModels.DailyOrders;
import com.smartlogistics.reporting.application.query.ReportModels.Last24Hours;
import com.smartlogistics.reporting.application.query.ReportModels.WarehouseStock;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/** Read model OKUMA tarafi (salt okunur sorgular; operasyonel servislerin veritabanlarina dokunmaz). */
@Repository
public class ReportQueryRepository {

    public record ShipmentStats(long total, long delivered, Double avgHoursToDispatch, Double avgHoursInTransit) {
    }

    public record StockTotals(long warehouses, BigDecimal onHand, BigDecimal reserved) {
    }

    private final JdbcClient jdbc;

    public ReportQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime ts(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }

    private static OffsetDateTime dayStart(LocalDate d) {
        return d.atStartOfDay().atOffset(ZoneOffset.UTC);
    }

    // ------------------------------------------------------------------ siparisler

    public Map<String, Long> orderStatusCounts() {
        return counts("SELECT status, count(*) AS n FROM order_facts GROUP BY status ORDER BY status");
    }

    public Last24Hours orderActivitySince(Instant since) {
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE created_at >= :s) AS created,
                       count(*) FILTER (WHERE delivered_at >= :s) AS delivered,
                       count(*) FILTER (WHERE status = 'FAILED' AND terminated_at >= :s) AS failed,
                       count(*) FILTER (WHERE status = 'CANCELLED' AND terminated_at >= :s) AS cancelled
                FROM order_facts
                """).param("s", ts(since))
                .query((rs, n) -> new Last24Hours(rs.getLong("created"), rs.getLong("delivered"), rs.getLong("failed"),
                        rs.getLong("cancelled"))).single();
    }

    /** from..to (her ikisi dahil) araligindaki gunluk siparis hareketleri; olay olmayan gunler sifirla doldurulur. */
    public List<DailyOrders> dailyOrders(LocalDate from, LocalDate to) {
        OffsetDateTime start = dayStart(from);
        OffsetDateTime end = dayStart(to.plusDays(1));
        Map<LocalDate, long[]> days = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            days.put(d, new long[4]);
        }
        accumulate(days, 0, "created_at", "", start, end);
        accumulate(days, 1, "delivered_at", "", start, end);
        accumulate(days, 2, "terminated_at", "AND status = 'FAILED'", start, end);
        accumulate(days, 3, "terminated_at", "AND status = 'CANCELLED'", start, end);
        List<DailyOrders> result = new ArrayList<>();
        days.forEach((day, v) -> result.add(new DailyOrders(day, v[0], v[1], v[2], v[3])));
        return result;
    }

    private void accumulate(Map<LocalDate, long[]> days, int slot, String column, String extra, OffsetDateTime start,
                            OffsetDateTime end) {
        // column ve extra YALNIZCA kodda sabit degerlerdir (kullanici girdisi degil).
        jdbc.sql("SELECT (" + column + " AT TIME ZONE 'UTC')::date AS day, count(*) AS n FROM order_facts WHERE "
                        + column + " >= :start AND " + column + " < :end " + extra + " GROUP BY 1")
                .param("start", start).param("end", end)
                .query((rs, i) -> Map.entry(rs.getObject("day", LocalDate.class), rs.getLong("n"))).list()
                .forEach(e -> {
                    long[] v = days.get(e.getKey());
                    if (v != null) {
                        v[slot] = e.getValue();
                    }
                });
    }

    // ------------------------------------------------------------------ sevkiyatlar

    public Map<String, Long> shipmentStatusCounts() {
        return counts("SELECT status, count(*) AS n FROM shipment_facts GROUP BY status ORDER BY status");
    }

    /** Verilen araliktaki (olusturulma zamanina gore) sevkiyat istatistikleri; sureler saat cinsindendir. */
    public ShipmentStats shipmentStats(Instant from, Instant to) {
        return jdbc.sql("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE status = 'DELIVERED') AS delivered,
                       avg(extract(epoch FROM (dispatched_at - created_at)) / 3600.0)
                           FILTER (WHERE dispatched_at IS NOT NULL AND created_at IS NOT NULL) AS to_dispatch,
                       avg(extract(epoch FROM (delivered_at - dispatched_at)) / 3600.0)
                           FILTER (WHERE delivered_at IS NOT NULL AND dispatched_at IS NOT NULL) AS in_transit
                FROM shipment_facts WHERE created_at >= :from AND created_at < :to
                """).param("from", ts(from)).param("to", ts(to))
                .query((rs, n) -> new ShipmentStats(rs.getLong("total"), rs.getLong("delivered"),
                        nullableDouble(rs.getObject("to_dispatch")), nullableDouble(rs.getObject("in_transit")))).single();
    }

    public List<CarrierStats> carrierStats(Instant from, Instant to) {
        return jdbc.sql("""
                SELECT carrier, count(*) AS n, count(*) FILTER (WHERE status = 'DELIVERED') AS delivered
                FROM shipment_facts WHERE created_at >= :from AND created_at < :to AND carrier IS NOT NULL
                GROUP BY carrier ORDER BY n DESC, carrier LIMIT 10
                """).param("from", ts(from)).param("to", ts(to))
                .query((rs, i) -> new CarrierStats(rs.getString("carrier"), rs.getLong("n"), rs.getLong("delivered")))
                .list();
    }

    // ------------------------------------------------------------------ stok

    public List<WarehouseStock> warehouseStock() {
        return jdbc.sql("""
                SELECT w.warehouse_id, r.code, r.name, r.city, count(*) AS skus,
                       sum(w.on_hand) AS on_hand, sum(w.reserved) AS reserved
                FROM stock_levels w LEFT JOIN warehouse_refs r ON r.warehouse_id = w.warehouse_id
                GROUP BY w.warehouse_id, r.code, r.name, r.city
                ORDER BY r.code NULLS LAST, w.warehouse_id
                """).query((rs, i) -> {
            BigDecimal onHand = rs.getBigDecimal("on_hand");
            BigDecimal reserved = rs.getBigDecimal("reserved");
            return new WarehouseStock(rs.getObject("warehouse_id", UUID.class), rs.getString("code"),
                    rs.getString("name"), rs.getString("city"), rs.getLong("skus"), onHand, reserved,
                    onHand.subtract(reserved));
        }).list();
    }

    public StockTotals stockTotals() {
        return jdbc.sql("SELECT count(DISTINCT warehouse_id) AS warehouses, coalesce(sum(on_hand), 0) AS on_hand, "
                        + "coalesce(sum(reserved), 0) AS reserved FROM stock_levels")
                .query((rs, i) -> new StockTotals(rs.getLong("warehouses"), rs.getBigDecimal("on_hand"),
                        rs.getBigDecimal("reserved"))).single();
    }

    // ------------------------------------------------------------------ tazelik

    public Optional<Instant> dataAsOf() {
        return jdbc.sql("SELECT last_event_at FROM projection_checkpoint WHERE name = 'projection'")
                .query((rs, i) -> rs.getObject("last_event_at", OffsetDateTime.class).toInstant()).optional();
    }

    private Map<String, Long> counts(String sql) {
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.sql(sql).query((rs, i) -> Map.entry(rs.getString("status"), rs.getLong("n"))).list()
                .forEach(e -> result.put(e.getKey(), e.getValue()));
        return result;
    }

    private static Double nullableDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : null;
    }
}

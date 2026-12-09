package com.smartlogistics.reporting.application.query;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Rapor yanit modelleri. Tum zamanlar UTC'dir; gunluk kovalar UTC takvim gunleridir. */
public final class ReportModels {

    private ReportModels() {
    }

    public record Dashboard(Instant generatedAt, Instant dataAsOf, boolean rebuilding, Orders orders, Shipments shipments,
                            Stock stock) {
    }

    public record Orders(long total, Map<String, Long> byStatus, Last24Hours last24Hours) {
    }

    public record Last24Hours(long created, long delivered, long failed, long cancelled) {
    }

    public record Shipments(long total, Map<String, Long> byStatus, Double avgHoursToDispatch, Double avgHoursInTransit) {
    }

    public record Stock(long warehouses, BigDecimal onHand, BigDecimal reserved, BigDecimal available) {
    }

    public record DailyOrders(LocalDate day, long created, long delivered, long failed, long cancelled) {
    }

    public record WarehouseStock(UUID warehouseId, String code, String name, String city, long skuCount,
                                 BigDecimal onHand, BigDecimal reserved, BigDecimal available) {
    }

    public record CarrierStats(String carrier, long shipments, long delivered) {
    }

    public record ShipmentPerformance(LocalDate from, LocalDate to, long total, long delivered, Double deliveryRate,
                                      Double avgHoursToDispatch, Double avgHoursInTransit, List<CarrierStats> carriers) {
    }

    public record StatusDistribution(long total, Map<String, Long> byStatus) {
    }
}

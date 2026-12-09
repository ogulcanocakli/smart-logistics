package com.smartlogistics.reporting.application.query;

import com.smartlogistics.reporting.application.projection.RebuildService;
import com.smartlogistics.reporting.application.query.ReportModels.CarrierStats;
import com.smartlogistics.reporting.application.query.ReportModels.Dashboard;
import com.smartlogistics.reporting.application.query.ReportModels.DailyOrders;
import com.smartlogistics.reporting.application.query.ReportModels.Last24Hours;
import com.smartlogistics.reporting.application.query.ReportModels.Orders;
import com.smartlogistics.reporting.application.query.ReportModels.ShipmentPerformance;
import com.smartlogistics.reporting.application.query.ReportModels.Shipments;
import com.smartlogistics.reporting.application.query.ReportModels.Stock;
import com.smartlogistics.reporting.application.query.ReportModels.StatusDistribution;
import com.smartlogistics.reporting.application.query.ReportModels.WarehouseStock;
import com.smartlogistics.reporting.infrastructure.persistence.ReportQueryRepository;
import com.smartlogistics.reporting.infrastructure.persistence.ReportQueryRepository.ShipmentStats;
import com.smartlogistics.reporting.infrastructure.persistence.ReportQueryRepository.StockTotals;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** Dashboard ve rapor sorgulari. Veri nihayetinde tutarlidir: yanitlar {@code dataAsOf} ile ne kadar guncel olduklarini soyler. */
@Service
public class ReportService {

    static final int MAX_RANGE_DAYS = 366;
    static final int DEFAULT_RANGE_DAYS = 30;

    private final ReportQueryRepository queries;
    private final RebuildService rebuild;
    private final Clock clock;

    public ReportService(ReportQueryRepository queries, RebuildService rebuild, Clock clock) {
        this.queries = queries;
        this.rebuild = rebuild;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard() {
        Instant now = Instant.now(clock);
        Map<String, Long> orderStatuses = queries.orderStatusCounts();
        Last24Hours activity = queries.orderActivitySince(now.minus(Duration.ofHours(24)));
        Map<String, Long> shipmentStatuses = queries.shipmentStatusCounts();
        ShipmentStats shipmentStats = queries.shipmentStats(Instant.EPOCH, now.plus(Duration.ofDays(1)));
        StockTotals stock = queries.stockTotals();
        return new Dashboard(now, queries.dataAsOf().orElse(null), rebuild.isRunning(),
                new Orders(sum(orderStatuses), orderStatuses, activity),
                new Shipments(sum(shipmentStatuses), shipmentStatuses, shipmentStats.avgHoursToDispatch(),
                        shipmentStats.avgHoursInTransit()),
                new Stock(stock.warehouses(), stock.onHand(), stock.reserved(), stock.onHand().subtract(stock.reserved())));
    }

    @Transactional(readOnly = true)
    public StatusDistribution orderStatus() {
        Map<String, Long> byStatus = queries.orderStatusCounts();
        return new StatusDistribution(sum(byStatus), byStatus);
    }

    @Transactional(readOnly = true)
    public List<DailyOrders> dailyOrders(LocalDate from, LocalDate to) {
        Range range = range(from, to);
        return queries.dailyOrders(range.from(), range.to());
    }

    @Transactional(readOnly = true)
    public List<WarehouseStock> warehouseStock() {
        return queries.warehouseStock();
    }

    @Transactional(readOnly = true)
    public ShipmentPerformance shipmentPerformance(LocalDate from, LocalDate to) {
        Range range = range(from, to);
        Instant start = range.from().atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = range.to().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        ShipmentStats stats = queries.shipmentStats(start, end);
        List<CarrierStats> carriers = queries.carrierStats(start, end);
        Double rate = stats.total() == 0 ? null : stats.delivered() / (double) stats.total();
        return new ShipmentPerformance(range.from(), range.to(), stats.total(), stats.delivered(), rate,
                stats.avgHoursToDispatch(), stats.avgHoursInTransit(), carriers);
    }

    record Range(LocalDate from, LocalDate to) {
    }

    /** Varsayilan: son 30 gun (bugun dahil). En fazla 366 gun; from &gt; to gecersiz. */
    Range range(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS - 1L);
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("from must not be after to");
        }
        if (Duration.between(start.atStartOfDay(), end.plusDays(1).atStartOfDay()).toDays() > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("The date range must not exceed " + MAX_RANGE_DAYS + " days");
        }
        return new Range(start, end);
    }

    private static long sum(Map<String, Long> counts) {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }
}

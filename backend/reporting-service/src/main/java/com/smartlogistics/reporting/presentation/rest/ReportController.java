package com.smartlogistics.reporting.presentation.rest;

import com.smartlogistics.reporting.application.projection.RebuildService;
import com.smartlogistics.reporting.application.query.ReportModels;
import com.smartlogistics.reporting.application.query.ReportService;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * Raporlar ve dashboard. Veri, olaylardan beslenen bir read model'den gelir (nihai tutarlilik; {@code dataAsOf} tazeligi
 * gosterir). Toplu veriler magaza bazinda sinirlanmaz: {@code report:read} yalnizca yonetim rollerindedir.
 */
@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports")
public class ReportController {

    private final ReportService reports;
    private final RebuildService rebuild;

    public ReportController(ReportService reports, RebuildService rebuild) {
        this.reports = reports;
        this.rebuild = rebuild;
    }

    @GetMapping("/dashboard")
    @RequiresPermission(Permissions.REPORT_READ)
    @Operation(summary = "Dashboard ozeti: siparis/sevkiyat/stok",
            description = "dataAsOf: uygulanan en yeni olayin zamani (veri bundan yeni olamaz). rebuilding: read model yeniden kuruluyor.")
    public ReportModels.Dashboard dashboard() {
        return reports.dashboard();
    }

    @GetMapping("/orders/status")
    @RequiresPermission(Permissions.REPORT_READ)
    @Operation(summary = "Siparis durum dagilimi")
    public ReportModels.StatusDistribution orderStatus() {
        return reports.orderStatus();
    }

    @GetMapping("/orders/daily")
    @RequiresPermission(Permissions.REPORT_READ)
    @Operation(summary = "Gunluk siparis hareketleri (olusan, teslim edilen, basarisiz, iptal)",
            description = "UTC gunleri; from/to dahil, varsayilan son 30 gun, en fazla 366 gun.")
    public List<ReportModels.DailyOrders> dailyOrders(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.dailyOrders(from, to);
    }

    @GetMapping("/stock/warehouses")
    @RequiresPermission(Permissions.REPORT_READ)
    @Operation(summary = "Depo bazli stok ozeti (eldeki, rezerve, kullanilabilir)")
    public List<ReportModels.WarehouseStock> warehouseStock() {
        return reports.warehouseStock();
    }

    @GetMapping("/shipments/performance")
    @RequiresPermission(Permissions.REPORT_READ)
    @Operation(summary = "Sevkiyat performansi: teslim orani, ortalama hazirlik ve tasima suresi, tasiyici dagilimi",
            description = "Sevkiyatlar olusturulma zamanina gore secilir; sureler saat cinsindendir.")
    public ReportModels.ShipmentPerformance shipmentPerformance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.shipmentPerformance(from, to);
    }

    // ------------------------------------------------------------------ yonetim

    @PostMapping("/admin/rebuild")
    @RequiresPermission(Permissions.REPORT_ADMIN)
    @Operation(summary = "Read model'i Kafka olaylarindan bastan yeniden olustur",
            description = "202 Accepted: arka planda calisir; suresince dashboard kismi gorunebilir (rebuilding=true). "
                    + "Zaten calisiyorsa 409. Ilerleme: GET /admin/rebuild.")
    public ResponseEntity<RebuildService.Status> rebuild() {
        return ResponseEntity.accepted().body(rebuild.start());
    }

    @GetMapping("/admin/rebuild")
    @RequiresPermission(Permissions.REPORT_ADMIN)
    @Operation(summary = "Son yeniden olusturma durumu")
    public RebuildService.Status rebuildStatus() {
        return rebuild.status();
    }
}

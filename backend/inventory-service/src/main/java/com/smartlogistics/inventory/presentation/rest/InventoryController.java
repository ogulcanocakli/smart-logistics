package com.smartlogistics.inventory.presentation.rest;

import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.inventory.application.command.AdjustStockCommand;
import com.smartlogistics.inventory.application.service.AdjustmentResult;
import com.smartlogistics.inventory.application.service.ReservationResult;
import com.smartlogistics.inventory.application.service.ReservationService;
import com.smartlogistics.inventory.application.service.StockService;
import com.smartlogistics.inventory.domain.repository.PageQuery;
import com.smartlogistics.inventory.presentation.request.AdjustmentRequest;
import com.smartlogistics.inventory.presentation.request.ReservationRequest;
import com.smartlogistics.inventory.presentation.response.AdjustmentResponse;
import com.smartlogistics.inventory.presentation.response.MovementResponse;
import com.smartlogistics.inventory.presentation.response.PageResponse;
import com.smartlogistics.inventory.presentation.response.ReservationResponse;
import com.smartlogistics.inventory.presentation.response.ReservationsResponse;
import com.smartlogistics.inventory.presentation.response.StockItemResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/inventory")
@Tag(name = "Inventory")
public class InventoryController {

    private final StockService stockService;
    private final ReservationService reservationService;

    public InventoryController(StockService stockService, ReservationService reservationService) {
        this.stockService = stockService;
        this.reservationService = reservationService;
    }

    @GetMapping
    @Operation(summary = "Stok listesi (depo/urun filtreli, sayfali)")
    @RequiresPermission(Permissions.INVENTORY_READ)
    public PageResponse<StockItemResponse> list(
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "updatedAt,desc") String sort) {
        return PageResponse.from(stockService.search(warehouseId, productId, pageQuery(page, size, sort))
                .map(StockItemResponse::from));
    }

    @GetMapping("/{warehouseId}/{productId}")
    @Operation(summary = "Stok detayi (Redis cache-aside; en fazla TTL kadar eski olabilir)")
    @RequiresPermission(Permissions.INVENTORY_READ)
    public StockItemResponse get(@PathVariable UUID warehouseId, @PathVariable UUID productId) {
        return StockItemResponse.from(stockService.get(warehouseId, productId));
    }

    @PostMapping("/adjustments")
    @Operation(summary = "Stok girisi / cikisi / duzeltmesi",
            description = "Idempotency-Key header'i ile guvenle tekrar denenebilir; tekrar durumunda 200 doner.")
    @RequiresPermission(Permissions.INVENTORY_ADJUST)
    public ResponseEntity<AdjustmentResponse> adjust(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdjustmentRequest request) {
        AdjustmentResult result = stockService.adjust(new AdjustStockCommand(request.warehouseId(),
                request.productId(), request.type(), request.quantity(), request.reason(), request.referenceId(),
                idempotencyKey));
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(AdjustmentResponse.from(result));
    }

    @PostMapping("/reservations")
    @Operation(summary = "Siparis icin stok rezerve et (hepsi ya da hicbiri)",
            description = "orderId idempotency anahtaridir: ayni icerikle tekrar 200 + replayed=true doner.")
    @RequiresPermission(Permissions.INVENTORY_RESERVE)
    public ResponseEntity<ReservationsResponse> reserve(@Valid @RequestBody ReservationRequest request) {
        ReservationResult result = reservationService.reserve(request.toCommand());
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ReservationsResponse.from(result));
    }

    @GetMapping("/reservations")
    @Operation(summary = "Bir siparisin rezervasyonlari")
    @RequiresPermission(Permissions.INVENTORY_READ)
    public List<ReservationResponse> reservationsByOrder(@RequestParam UUID orderId) {
        return reservationService.findByOrder(orderId).stream().map(ReservationResponse::from).toList();
    }

    @GetMapping("/reservations/{id}")
    @Operation(summary = "Rezervasyon detayi")
    @RequiresPermission(Permissions.INVENTORY_READ)
    public ReservationResponse reservation(@PathVariable UUID id) {
        return ReservationResponse.from(reservationService.get(id));
    }

    @PostMapping("/reservations/{id}/release")
    @Operation(summary = "Rezervasyonu serbest birak (idempotent)")
    @RequiresPermission(Permissions.INVENTORY_RESERVE)
    public ReservationResponse release(@PathVariable UUID id) {
        return ReservationResponse.from(reservationService.release(id));
    }

    @PostMapping("/orders/{orderId}/reservations/release")
    @Operation(summary = "Bir siparisin tum rezervasyonlarini serbest birak (saga compensation, idempotent)")
    @RequiresPermission(Permissions.INVENTORY_RESERVE)
    public List<ReservationResponse> releaseByOrder(@PathVariable UUID orderId) {
        return reservationService.releaseByOrder(orderId).stream().map(ReservationResponse::from).toList();
    }

    @GetMapping("/movements")
    @Operation(summary = "Stok hareket gecmisi")
    @RequiresPermission(Permissions.INVENTORY_READ)
    public PageResponse<MovementResponse> movements(
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productId,
            @RequestParam(required = false) UUID referenceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        return PageResponse.from(stockService.movements(warehouseId, productId, referenceId,
                pageQuery(page, size, sort)).map(MovementResponse::from));
    }

    private static PageQuery pageQuery(int page, int size, String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        return new PageQuery(page, size, parts[0].trim(), desc);
    }
}

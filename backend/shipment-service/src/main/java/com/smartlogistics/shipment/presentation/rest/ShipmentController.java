package com.smartlogistics.shipment.presentation.rest;

import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.shipment.domain.exception.ShipmentNotFoundException;
import com.smartlogistics.shipment.domain.model.Shipment;
import com.smartlogistics.shipment.application.service.ShipmentService;
import com.smartlogistics.shipment.domain.model.ShipmentStatus;
import com.smartlogistics.shipment.domain.repository.PageQuery;
import com.smartlogistics.shipment.presentation.request.DeliverRequest;
import com.smartlogistics.shipment.presentation.request.DispatchRequest;
import com.smartlogistics.shipment.presentation.request.TrackingEventRequest;
import com.smartlogistics.shipment.presentation.response.PageResponse;
import com.smartlogistics.shipment.presentation.response.ShipmentResponse;
import com.smartlogistics.shipment.presentation.response.TrackingEventResponse;
import com.smartlogistics.shipment.presentation.response.TrackingResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shipments")
@Tag(name = "Shipments")
public class ShipmentController {

    private final ShipmentService service;

    public ShipmentController(ShipmentService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Sevkiyat listesi (durum/siparis filtreli, sayfali)")
    @RequiresPermission(Permissions.SHIPMENT_READ)
    public PageResponse<ShipmentResponse> list(
            @RequestParam(required = false) ShipmentStatus status,
            @RequestParam(required = false) UUID orderId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        // magazaya bagli kullanici yalnizca kendi magazasinin sevkiyatlarini gorur
        return PageResponse.from(service.search(status, orderId, CurrentUser.storeScope().orElse(null), new PageQuery(page, size, parts[0].trim(), desc))
                .map(ShipmentResponse::from));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Sevkiyat detayi")
    @RequiresPermission(Permissions.SHIPMENT_READ)
    public ShipmentResponse get(@PathVariable UUID id) {
        return ShipmentResponse.from(visible(id));
    }

    @PostMapping("/{id}/dispatch")
    @Operation(summary = "Sevkiyati depodan cikar (READY -> DISPATCHED, idempotent)",
            description = "Siparis hazirlanmadan (sevkiyat READY degilken) 409. Tasiyici/arac bilgileri simulasyondur.")
    @RequiresPermission(Permissions.SHIPMENT_DISPATCH)
    public ShipmentResponse dispatch(@PathVariable UUID id, @Valid @RequestBody DispatchRequest request) {
        visible(id);
        return ShipmentResponse.from(service.dispatch(id, request.toCommand(), actor()));
    }

    @PostMapping("/{id}/deliver")
    @Operation(summary = "Teslim edildi (DISPATCHED -> DELIVERED, idempotent)",
            description = "Teslimat belgesi MongoDB'ye yazilir; MongoDB erisilemezse 503 ve durum degismez.")
    @RequiresPermission(Permissions.SHIPMENT_DELIVER)
    public ShipmentResponse deliver(@PathVariable UUID id, @Valid @RequestBody DeliverRequest request) {
        visible(id);
        return ShipmentResponse.from(service.deliver(id, request.toCommand(), actor()));
    }

    @GetMapping("/{id}/tracking")
    @Operation(summary = "Takip gecmisi: yasam dongusu (PostgreSQL) + serbest takip noktalari (MongoDB), zamana gore sirali")
    @RequiresPermission(Permissions.SHIPMENT_READ)
    public TrackingResponse tracking(@PathVariable UUID id) {
        visible(id);
        return TrackingResponse.from(service.timeline(id));
    }

    @PostMapping("/{id}/tracking")
    @Operation(summary = "Yoldaki (DISPATCHED) sevkiyata serbest alanli takip noktasi ekle")
    @RequiresPermission(Permissions.SHIPMENT_TRACK)
    public ResponseEntity<TrackingEventResponse> addTracking(@PathVariable UUID id,
                                                             @Valid @RequestBody TrackingEventRequest request) {
        visible(id);
        TrackingEventResponse created = TrackingEventResponse.from(service.addTrackingEvent(id, request.toCommand()));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(created);
    }

    /** Sevkiyati yukler; magazaya bagli kullanici baska magazanin sevkiyatini goremez (404). */
    private Shipment visible(UUID id) {
        Shipment shipment = service.get(id);
        if (!CurrentUser.canAccessStore(shipment.getStoreId())) {
            throw new ShipmentNotFoundException(id);
        }
        return shipment;
    }

    private static String actor() {
        return CurrentUser.actorOr(ShipmentService.ACTOR_API);
    }
}

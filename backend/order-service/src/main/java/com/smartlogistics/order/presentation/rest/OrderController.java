package com.smartlogistics.order.presentation.rest;

import com.smartlogistics.security.CurrentUser;
import com.smartlogistics.security.Permissions;
import com.smartlogistics.security.RequiresPermission;
import com.smartlogistics.order.domain.exception.OrderNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import com.smartlogistics.order.application.service.CreateOrderResult;
import com.smartlogistics.order.application.service.OrderService;
import com.smartlogistics.order.domain.model.Order;
import com.smartlogistics.order.domain.model.OrderStatus;
import com.smartlogistics.order.domain.repository.PageQuery;
import com.smartlogistics.order.presentation.request.CancelOrderRequest;
import com.smartlogistics.order.presentation.request.CreateOrderRequest;
import com.smartlogistics.order.presentation.response.OrderResponse;
import com.smartlogistics.order.presentation.response.OrderStatusResponse;
import com.smartlogistics.order.presentation.response.PageResponse;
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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Siparis olustur (asenkron saga baslar)",
            description = "202 Accepted: siparis kaydedildi, stok rezervasyonu surmekte. Sonucu GET /orders/{id}/status ile "
                    + "izleyin. Idempotency-Key ile guvenle tekrar denenebilir; tekrarda 200 doner.")
    @RequiresPermission(Permissions.ORDER_CREATE)
    public ResponseEntity<OrderResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        if (!CurrentUser.canAccessStore(request.storeId())) {
            throw new AccessDeniedException("User is not allowed to create orders for this store");
        }
        CreateOrderResult result = service.create(request.toCommand(idempotencyKey), actor());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(result.order().getId()).toUri();
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.ACCEPTED).location(location)
                .body(OrderResponse.from(result.order()));
    }

    @GetMapping
    @Operation(summary = "Siparis listesi (durum/magaza filtreli, sayfali)")
    @RequiresPermission(Permissions.ORDER_READ)
    public PageResponse<OrderResponse> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) UUID storeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        UUID scope = CurrentUser.storeScope().orElse(null);
        if (scope != null && storeId != null && !scope.equals(storeId)) {
            throw new AccessDeniedException("User is not allowed to list orders of another store");
        }
        UUID effectiveStore = scope != null ? scope : storeId; // magazaya bagli kullanici yalnizca kendi siparislerini gorur
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        return PageResponse.from(service.search(status, effectiveStore, new PageQuery(page, size, parts[0].trim(), desc))
                .map(OrderResponse::from));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Siparis detayi")
    @RequiresPermission(Permissions.ORDER_READ)
    public OrderResponse get(@PathVariable UUID id) {
        return OrderResponse.from(visible(id));
    }

    @GetMapping("/{id}/status")
    @Operation(summary = "Surec durumu: siparis durumu, saga adimi ve gecis gecmisi")
    @RequiresPermission(Permissions.ORDER_READ)
    public OrderStatusResponse status(@PathVariable UUID id) {
        visible(id);
        return OrderStatusResponse.from(service.process(id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Iptal istegi (idempotent)",
            description = "202 Accepted. Rezervasyon/hazirlik asamasindaysa stok serbest birakma onayi beklenir "
                    + "(CANCELLATION_PENDING -> CANCELLED). Sevkiyat basladiktan sonra 409.")
    @RequiresPermission(Permissions.ORDER_CANCEL)
    public ResponseEntity<OrderResponse> cancel(@PathVariable UUID id,
                                                @Valid @RequestBody(required = false) CancelOrderRequest request) {
        visible(id);
        Order order = service.cancel(id, request == null ? null : request.reason(), actor());
        return ResponseEntity.accepted().body(OrderResponse.from(order));
    }

    @PostMapping("/{id}/prepare")
    @Operation(summary = "Hazirlik basladi (CONFIRMED -> PREPARING) - depo operatoru")
    @RequiresPermission(Permissions.ORDER_PREPARE)
    public OrderResponse prepare(@PathVariable UUID id) {
        return OrderResponse.from(service.startPreparation(id, actor()));
    }

    @PostMapping("/{id}/ready")
    @Operation(summary = "Sevkiyata hazir (PREPARING -> READY_FOR_SHIPMENT) - depo operatoru")
    @RequiresPermission(Permissions.ORDER_PREPARE)
    public OrderResponse ready(@PathVariable UUID id) {
        return OrderResponse.from(service.markReadyForShipment(id, actor()));
    }

    /** Siparisi yukler; magazaya bagli kullanici baska magazanin siparisini goremez (404: varligi da belli etme). */
    private Order visible(UUID id) {
        Order order = service.get(id);
        if (!CurrentUser.canAccessStore(order.getStoreId())) {
            throw new OrderNotFoundException(id);
        }
        return order;
    }

    private static String actor() {
        return CurrentUser.actorOr(OrderService.ACTOR_API);
    }
}

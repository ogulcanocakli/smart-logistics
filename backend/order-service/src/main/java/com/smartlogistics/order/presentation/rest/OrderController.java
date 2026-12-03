package com.smartlogistics.order.presentation.rest;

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
    public ResponseEntity<OrderResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        CreateOrderResult result = service.create(request.toCommand(idempotencyKey));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(result.order().getId()).toUri();
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.ACCEPTED).location(location)
                .body(OrderResponse.from(result.order()));
    }

    @GetMapping
    @Operation(summary = "Siparis listesi (durum/magaza filtreli, sayfali)")
    public PageResponse<OrderResponse> list(
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) UUID storeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        String[] parts = sort.split(",");
        boolean desc = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        return PageResponse.from(service.search(status, storeId, new PageQuery(page, size, parts[0].trim(), desc))
                .map(OrderResponse::from));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Siparis detayi")
    public OrderResponse get(@PathVariable UUID id) {
        return OrderResponse.from(service.get(id));
    }

    @GetMapping("/{id}/status")
    @Operation(summary = "Surec durumu: siparis durumu, saga adimi ve gecis gecmisi")
    public OrderStatusResponse status(@PathVariable UUID id) {
        return OrderStatusResponse.from(service.process(id));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Iptal istegi (idempotent)",
            description = "202 Accepted. Rezervasyon/hazirlik asamasindaysa stok serbest birakma onayi beklenir "
                    + "(CANCELLATION_PENDING -> CANCELLED). Sevkiyat basladiktan sonra 409.")
    public ResponseEntity<OrderResponse> cancel(@PathVariable UUID id,
                                                @Valid @RequestBody(required = false) CancelOrderRequest request) {
        Order order = service.cancel(id, request == null ? null : request.reason(),
                OrderService.ACTOR_API);
        return ResponseEntity.accepted().body(OrderResponse.from(order));
    }

    @PostMapping("/{id}/prepare")
    @Operation(summary = "Hazirlik basladi (CONFIRMED -> PREPARING) - depo operatoru")
    public OrderResponse prepare(@PathVariable UUID id) {
        return OrderResponse.from(service.startPreparation(id, OrderService.ACTOR_API));
    }

    @PostMapping("/{id}/ready")
    @Operation(summary = "Sevkiyata hazir (PREPARING -> READY_FOR_SHIPMENT) - depo operatoru")
    public OrderResponse ready(@PathVariable UUID id) {
        return OrderResponse.from(service.markReadyForShipment(id, OrderService.ACTOR_API));
    }
}

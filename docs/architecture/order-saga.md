# Sipariş saga'sı

Karar ve gerekçeler: [ADR-007](../adr/007-saga-orchestration.md). Event şemaları: [`docs/events`](../events/README.md).

## Başarılı akış

```mermaid
sequenceDiagram
    participant C as İstemci
    participant O as Order Service
    participant K as Kafka
    participant I as Inventory Service

    C->>O: POST /orders (Idempotency-Key)
    O->>O: sipariş + saga + outbox (OrderCreated) — tek transaction
    O-->>C: 202 Accepted (RESERVING_STOCK)
    O->>K: OrderCreated (key = orderId)
    K->>I: OrderCreated
    I->>I: inbox + atomik rezervasyon + outbox (InventoryReserved)
    I->>K: InventoryReserved
    K->>O: InventoryReserved
    O->>O: RESERVING_STOCK → CONFIRMED, saga FULFILLMENT
    O->>K: OrderConfirmed
    C->>O: GET /orders/{id}/status (CONFIRMED)
```

## Stok yetersiz (telafi gerekmez)

```mermaid
sequenceDiagram
    participant O as Order Service
    participant I as Inventory Service
    O->>I: OrderCreated
    I->>I: SAVEPOINT içinde rezervasyon dener → yetersiz → savepoint geri alınır
    I->>O: InventoryReservationFailed (INSUFFICIENT_STOCK, requested, available)
    O->>O: RESERVING_STOCK → FAILED (saga FAILED)
    O->>O: OrderFailed
```

## İptal ve telafi

```mermaid
sequenceDiagram
    participant C as İstemci
    participant O as Order Service
    participant I as Inventory Service
    C->>O: POST /orders/{id}/cancel
    O->>O: → CANCELLATION_PENDING (saga COMPENSATING, deadline)
    O-->>C: 202 Accepted
    O->>I: OrderCancellationRequested
    I->>I: rezervasyonları serbest bırak (yoksa boş onay)
    I->>O: InventoryReleased
    O->>O: CANCELLATION_PENDING → CANCELLED (saga CANCELLED)
    O->>O: OrderCancelled
```

## Zaman aşımları

```mermaid
stateDiagram-v2
    [*] --> RESERVING_STOCK
    RESERVING_STOCK --> CONFIRMED: InventoryReserved
    RESERVING_STOCK --> FAILED: InventoryReservationFailed
    RESERVING_STOCK --> CANCELLATION_PENDING: iptal veya RESERVATION_TIMEOUT
    CONFIRMED --> PREPARING
    CONFIRMED --> CANCELLATION_PENDING: iptal
    PREPARING --> READY_FOR_SHIPMENT
    PREPARING --> CANCELLATION_PENDING: iptal
    CANCELLATION_PENDING --> CANCELLED: InventoryReleased
    CANCELLATION_PENDING --> FAILED: COMPENSATION_TIMEOUT
    READY_FOR_SHIPMENT --> SHIPPED: Milestone 5
    SHIPPED --> DELIVERED: Milestone 5
```

| Takılma | Algılama | Sonuç |
|---|---|---|
| Inventory `OrderCreated`'a cevap vermedi | `saga_instances.deadline_at` (2 dk) | `CANCELLATION_PENDING` + `OrderCancellationRequested` (geç bir rezervasyon sızmasın) |
| Compensation onayı gelmedi | `deadline_at` (5 dk) | `FAILED` (`COMPENSATION_TIMEOUT`) — manuel müdahale |

## Neden tutarlı kalıyor?
- Aynı siparişin tüm event'leri aynı partition'da sıralıdır → iptal, rezervasyonu geçemez.
- Her handler durum bazlıdır → tekrar, geç ve sırası bozuk event'ler zararsızdır.
- Sipariş/saga güncellemeleri sürüm kontrollüdür → eşzamanlı iptal ve saga cevabı birbirini ezemez.
- Her adımda "durum değişikliği + giden event" aynı transaction'dadır (Outbox) → kayıp event yok.

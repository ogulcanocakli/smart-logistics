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

## Sevkiyat: planlama, hazırlık, sevk, teslim (Milestone 5)

```mermaid
sequenceDiagram
    participant O as Order Service
    participant K as Kafka
    participant S as Shipment Service
    participant M as MongoDB
    O->>K: OrderConfirmed (teslimat noktası + kalemler)
    K->>S: OrderConfirmed
    S->>S: inbox + sevkiyat (CREATED) + outbox (ShipmentCreated)
    S->>K: ShipmentCreated
    K->>O: ShipmentCreated
    O->>O: saga SHIPMENT_CREATION → FULFILLMENT, shipmentId kaydedilir
    Note over O: depo operatörü: prepare → ready (READY_FOR_SHIPMENT)
    O->>K: OrderReadyForShipment
    K->>S: OrderReadyForShipment
    S->>S: CREATED → READY
    Note over S: operatör: POST /shipments/{id}/dispatch (yalnızca READY)
    S->>K: ShipmentDispatched
    K->>O: ShipmentDispatched → Order SHIPPED
    S->>M: takip noktaları (serbest alanlı)
    Note over S,M: POST /shipments/{id}/deliver
    S->>M: teslimat belgesi (önce)
    S->>S: DISPATCHED → DELIVERED + outbox (ShipmentDelivered)
    S->>K: ShipmentDelivered
    K->>O: ShipmentDelivered → Order DELIVERED, saga COMPLETED
```

## Sevkiyat oluşturulamazsa (telafi → FAILED)

```mermaid
sequenceDiagram
    participant O as Order Service
    participant S as Shipment Service
    participant I as Inventory Service
    O->>S: OrderConfirmed
    S->>S: kapasite aşıldı (veya hiç cevap yok → SHIPMENT_TIMEOUT)
    S->>O: ShipmentCreationFailed (CAPACITY_EXCEEDED)
    O->>O: CONFIRMED → CANCELLATION_PENDING (saga COMPENSATING, failureReason)
    O->>I: OrderCancellationRequested (SHIPMENT_CREATION_FAILED)
    O->>S: (aynı event) var olan sevkiyatı iptal et
    I->>O: InventoryReleased
    O->>O: CANCELLATION_PENDING → FAILED (CANCELLED değil)
    O->>O: OrderFailed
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
    CONFIRMED --> PREPARING: sevkiyat planlandıktan sonra
    CONFIRMED --> CANCELLATION_PENDING: iptal veya ShipmentCreationFailed / SHIPMENT_TIMEOUT
    PREPARING --> READY_FOR_SHIPMENT
    PREPARING --> CANCELLATION_PENDING: iptal
    CANCELLATION_PENDING --> CANCELLED: InventoryReleased (kullanıcı iptali)
    CANCELLATION_PENDING --> FAILED: InventoryReleased (hata kaynaklı telafi) veya COMPENSATION_TIMEOUT
    READY_FOR_SHIPMENT --> SHIPPED: ShipmentDispatched
    SHIPPED --> DELIVERED: ShipmentDelivered
```

| Takılma | Algılama | Sonuç |
|---|---|---|
| Inventory `OrderCreated`'a cevap vermedi | `saga_instances.deadline_at` (2 dk) | `CANCELLATION_PENDING` + `OrderCancellationRequested` (geç bir rezervasyon sızmasın) |
| Shipment `OrderConfirmed`'a cevap vermedi | `deadline_at` (2 dk, `SHIPMENT_CREATION` adımı) | `CANCELLATION_PENDING` + `OrderCancellationRequested` (`SHIPMENT_TIMEOUT`); onaydan sonra `FAILED` |
| Compensation onayı gelmedi | `deadline_at` (5 dk) | `FAILED` (`COMPENSATION_TIMEOUT`) — manuel müdahale |

## Neden tutarlı kalıyor?
- Aynı siparişin tüm event'leri aynı partition'da sıralıdır → iptal, rezervasyonu geçemez.
- Her handler durum bazlıdır → tekrar, geç ve sırası bozuk event'ler zararsızdır.
- Sipariş/saga güncellemeleri sürüm kontrollüdür → eşzamanlı iptal ve saga cevabı birbirini ezemez.
- Her adımda "durum değişikliği + giden event" aynı transaction'dadır (Outbox) → kayıp event yok.

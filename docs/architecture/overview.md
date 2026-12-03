# Mimari özet (güncel durum)

Hedef mimari için bkz. kök dizindeki `SmartLogistics.md`. Bu sayfa **şu an gerçekten çalışan** parçaları gösterir.

```mermaid
flowchart LR
    C[İstemci] --> GW[gateway-service :8080]
    GW --> PR[product-service :8081]
    GW --> WH[warehouse-service :8082]
    PR --> PG[(PostgreSQL<br/>product_db)]
    WH --> PG2[(PostgreSQL<br/>warehouse_db)]
    GW --> IV[inventory-service :8083]
    IV --> PG3[(PostgreSQL<br/>inventory_db)]
    IV -. cache .-> RD[(Redis)]
    K[(Kafka)]:::idle
    R[(RabbitMQ)]:::idle
    classDef idle stroke-dasharray: 4 4,opacity:0.6
```

Kesik çizgili bileşenler Docker Compose'da ayakta ama henüz hiçbir servis tarafından kullanılmıyor
(Kafka → Milestone 3, RabbitMQ → Milestone 6). Redis yalnızca Inventory'nin okuma cache'i olarak kullanılır.

## Tamamlanan (Milestone 0–2)
- Gateway: route'lar, CORS, `X-Correlation-Id`, `Location` header yeniden yazımı.
- Product / Warehouse: CRUD, Flyway, Problem Details, OpenAPI, Testcontainers testleri.
- Servis başına ayrı PostgreSQL database + kullanıcı.
- Inventory: stok bakiyesi, hareket defteri (ledger), atomik rezervasyon, idempotency ve Redis cache-aside okuma
  (karar: [ADR-008](../adr/008-inventory-concurrency-control.md)).

## Bilinen kısıtlar
- Kimlik doğrulama yok (Milestone 6). Gateway şu an herkese açık route'lar sunar.
- Product/Warehouse/Inventory event üretmez (outbox: Milestone 3).
- Inventory, `productId` ve `warehouseId` değerlerini Product/Warehouse servislerine karşı doğrulamaz
  (servisler arası senkron bağımlılık kurmamak için; event ile beslenen yerel referans Milestone 3 sonrası değerlendirilecek).
- Rezervasyonda `expires_at`/süre aşımı, `TRANSFER` hareketi, minimum stok uyarısı ve `CONSUMED` geçişi (Shipment, Milestone 5) henüz yok.
- Reconciliation job yok; defter toplamı ↔ bakiye kontrolü testlerde yapılır (`StockMovementRepository.totals`).
- Gateway'de rate limiting ve circuit breaker henüz yok.

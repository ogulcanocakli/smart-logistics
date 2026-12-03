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
    GW --> OR[order-service :8084]
    OR --> PG4[(PostgreSQL<br/>order_db)]
    GW --> SH[shipment-service :8085]
    SH --> PG5[(PostgreSQL<br/>shipment_db)]
    SH --> MG[(MongoDB<br/>shipment_db)]
    SH -. outbox .-> K
    K -. order events .-> SH
    K -. shipment events .-> OR
    OR -. outbox .-> K
    K -. inventory events .-> OR
    K -. order events .-> IV
    IV --> PG3[(PostgreSQL<br/>inventory_db)]
    IV -. cache .-> RD[(Redis)]
    PR -. outbox .-> K[(Kafka)]
    WH -. outbox .-> K
    IV -. outbox .-> K
    K -. product/warehouse events .-> IV
    R[(RabbitMQ)]:::idle
    classDef idle stroke-dasharray: 4 4,opacity:0.6
```

Kesik çizgili bileşen (RabbitMQ) Docker Compose'da ayakta ama henüz hiçbir servis tarafından kullanılmıyor (Milestone 6).
Noktalı oklar asenkron Kafka akışıdır. Redis yalnızca Inventory'nin okuma cache'i olarak kullanılır.

## Tamamlanan (Milestone 0–5)
- Gateway: route'lar, CORS, `X-Correlation-Id`, `Location` header yeniden yazımı.
- Product / Warehouse: CRUD, Flyway, Problem Details, OpenAPI, Testcontainers testleri.
- Servis başına ayrı PostgreSQL database + kullanıcı.
- Mesajlaşma altyapısı (Milestone 3, [ADR-006](../adr/006-transactional-outbox-and-inbox.md),
  [ADR-013](../adr/013-shared-messaging-library.md)): Product/Warehouse/Inventory event'leri **Transactional Outbox** ile üretir
  (`outbox_events` + relay, `SKIP LOCKED`, aggregate bazında sıra, backoff); Inventory Product/Warehouse event'lerini **inbox**
  (`processed_events`) ile idempotent tüketir; kalıcı/tükenen hatalar `<topic>.DLT`'ye gider. Event kataloğu: [`docs/events`](../events/README.md).
- Order & Saga (Milestone 4, [ADR-007](../adr/007-saga-orchestration.md), [diyagramlar](order-saga.md)): Order Service saga orchestrator;
  `OrderCreated → InventoryReserved/InventoryReservationFailed → CONFIRMED/FAILED`, iptalde `OrderCancellationRequested → InventoryReleased → CANCELLED`.
  Durum makinesi + geçiş geçmişi, saga zaman aşımları, sürüm kontrollü güncellemeler, `Idempotency-Key`.
- Shipment (Milestone 5, [ADR-009](../adr/009-postgresql-and-mongodb-boundaries.md)): sevkiyat PostgreSQL'de (durum + yetkili geçmiş, Outbox),
  esnek takip noktaları ve teslimat belgesi MongoDB'de; `GET /shipments/{id}/tracking` ikisini birleştirir. Saga'ya `SHIPMENT_CREATION` adımı
  ve hata kaynaklı telafi (`FAILED`) eklendi (ADR-007 uzantısı); sevkiyat `OrderConfirmed` ile planlanır, `OrderReadyForShipment` ile `READY` olur.
- Inventory: stok bakiyesi, hareket defteri (ledger), atomik rezervasyon, idempotency ve Redis cache-aside okuma
  (karar: [ADR-008](../adr/008-inventory-concurrency-control.md)).

## Bilinen kısıtlar
- Kimlik doğrulama yok (Milestone 6). Gateway şu an herkese açık route'lar sunar.
- Inventory artık Product/Warehouse event'lerinden yerel referans tabloları (`product_refs`, `warehouse_refs`) besliyor, ancak
  `productId`/`warehouseId` doğrulamasında **kullanmıyor** (eventual consistency: yeni oluşturulan ürüne hemen stok girilebilmeli).
  Katı/gevşek doğrulama politikası ayrı bir karar olarak bırakıldı.
- Outbox/inbox "at-least-once" garantisi verir; exactly-once değildir. Tüketiciler idempotent olmak zorundadır.
- Kalıcı olarak yayınlanamayan bir outbox satırı kendi aggregate'inin sonraki event'lerini bekletir; backlog metriği/alarmı Milestone 9'da.
- Kafka/DLT izleme (consumer lag, DLT sayacı) yalnızca `scripts/dlt.sh` ile elle yapılır; metrikler Milestone 9'da.
- Rezervasyonda `expires_at`/süre aşımı, `TRANSFER` hareketi, minimum stok uyarısı ve `CONSUMED` geçişi (Shipment, Milestone 5) henüz yok.
- Reconciliation job yok; defter toplamı ↔ bakiye kontrolü testlerde yapılır (`StockMovementRepository.totals`).
- Gateway'de rate limiting ve circuit breaker henüz yok.
- `PREPARING`/`READY_FOR_SHIPMENT` operatör endpoint'leriyle ilerler (kimlik/rol denetimi Milestone 6'da); `SHIPPED`/`DELIVERED` Shipment
  event'lerinden gelir. Taşıyıcı ve araç bilgileri simülasyondur (sevk anında elle girilir); canlı konum sağlayıcısı yoktur.
- Sevkiyat kapasite kuralı basit bir simülasyondur (`shipment.max-total-quantity`, toplam miktar); gerçek taşıma planlaması yoktur.
- Teslimat başarısızlığı, iade ve sevkiyat bölme (birden çok sevkiyat/sipariş) yoktur: sipariş başına tek sevkiyat.
- MongoDB düşerse takip noktası ekleme ve teslim hızlıca `503` döner (durum değişmez), `GET /tracking` yalnızca yaşam döngüsüyle `degraded: true` döner; Order saga'sının geri kalanı etkilenmez.
- Depo eşleştirme yok: sipariş istemcinin verdiği `warehouseId`'yi kullanır; stok yetersizse sipariş `FAILED` olur (başka depoyu deneme yok).
- Order Service ürün/depo varlığını doğrulamaz; kullanılamaz depo/ürün Inventory tarafında `InventoryReservationFailed` olarak sonuçlanır.
- Sevkiyat başladıktan sonra iptal desteklenmez (ayrı iade süreci kapsam dışı).

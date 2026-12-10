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
    GW --> ID[identity-service :8086]
    ID --> PG6[(PostgreSQL<br/>identity_db)]
    GW -. auth hız sınırı .-> RD
    GW --> NT[notification-service :8087]
    NT --> PG7[(PostgreSQL<br/>notification_db)]
    K -. order events .-> NT
    GW --> SE[search-service :8088]
    SE --> ES[(Elasticsearch)]
    K -. product/order/shipment events .-> SE
    GW --> RP[reporting-service :8089]
    RP --> PG8[(PostgreSQL<br/>reporting_db)]
    K -. order/shipment/inventory/warehouse events .-> RP
    NT -. PENDING görevler .-> R[(RabbitMQ)]
    R -. worker + retry/DLQ .-> NT
```

Noktalı oklar asenkron akıştır (Kafka olayları; Notification için RabbitMQ görev kuyruğu). Redis, Inventory'nin okuma cache'i ve
gateway'in auth uçları hız sınırı için kullanılır. Token'ı yalnızca Identity imzalar; diğer tüm servisler ve gateway genel anahtarla doğrular.

## Güvenlik katmanları (Milestone 6, [ADR-010](../adr/010-jwt-identity-and-authorization.md))
1. **Gateway:** geçerli JWT yoksa 401 (arka uca gitmez); auth uçlarında IP başına hız sınırı; actuator uçları dış kapıdan hiç açık değildir (yalnızca ayrı yönetim portunda, iç ağda).
2. **Her servis:** token'ı yeniden doğrular (RS256, iss/aud/exp) ve her endpoint'te `@RequiresPermission` ister; açılışta korumasız endpoint varsa servis başlamaz.
3. **Satır bazlı yetki:** mağaza operatörü yalnızca kendi mağazasının verisini görür (başka mağazanın kaynağı 404).
4. **Sırlar:** özel anahtar yalnızca Identity'de (Docker secret), repoda anahtar/parola yoktur; parolalar BCrypt; hiçbir şey loglanmaz.

## Arama ve raporlama (Milestone 7)
`search-service` (8088, Elasticsearch) ve `reporting-service` (8089, `reporting_db`) yalnızca Kafka olaylarından beslenen **türetilmiş** verilerdir ve olaylardan
yeniden oluşturulabilir ([ADR-015](../adr/015-search-projection-and-rebuild.md), [ADR-016](../adr/016-reporting-read-model.md), [runbook](../runbooks/search-and-reporting.md)).

## Yönetim paneli (Milestone 8)
`frontend/admin-dashboard` (Angular 22 + Material) nginx ile sunulur (`:4200`) ve `/api/`'yi gateway'e aynı origin üzerinden vekil eder; token bellekte, sıkı CSP,
izne dayalı arayüz yalnızca UX'tir (yetki backend'de) — [ADR-017](../adr/017-angular-admin-dashboard.md), [runbook](../runbooks/frontend.md).

## Üretim hazırlığı (Milestone 9)
Gözlemlenebilirlik (Prometheus, Grafana, Jaeger, JSON log), CI/CD, Kubernetes ve güvenlik incelemesi: [production-readiness.md](production-readiness.md) (diyagramlar),
[ADR-018](../adr/018-observability.md), [ADR-019](../adr/019-ci-and-image-build.md), [ADR-020](../adr/020-kubernetes-deployment.md), [güvenlik incelemesi](../security/review-milestone-9.md).
Metrik/sağlık uçları artık **ayrı yönetim portundadır** (9090, hosta yayınlanmaz); dış kapıdan (gateway) `/actuator/*` okunamaz.

## Tamamlanan (Milestone 0–9)
- Identity & Notifications (Milestone 6): `identity-service` (kullanıcı/rol/izin, JWT + dönen refresh token, kilitleme),
  `shared/security` (doğrulama, izin anotasyonu, uç denetimi), gateway güvenliği + hız sınırı; `notification-service`
  ([ADR-014](../adr/014-notification-delivery-pipeline.md)): Kafka → bildirim tablosu → RabbitMQ (yayın onaylı) → idempotent worker →
  mock e-posta; bloklayıcı retry, FAILED + DLQ, abonelikler, uygulama içi gelen kutusu.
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
- Access token anında iptal edilemez (≤15 dk); tek imza anahtarı (JWKS yok); MFA/self-servis kayıt yok (bkz. ADR-010).
- Bildirim teslimatı at-least-once'tır; e-posta adaptörü mock'tur; DLQ otomatik tüketilmez (bkz. ADR-014).
- Inventory artık Product/Warehouse event'lerinden yerel referans tabloları (`product_refs`, `warehouse_refs`) besliyor, ancak
  `productId`/`warehouseId` doğrulamasında **kullanmıyor** (eventual consistency: yeni oluşturulan ürüne hemen stok girilebilmeli).
  Katı/gevşek doğrulama politikası ayrı bir karar olarak bırakıldı.
- Outbox/inbox "at-least-once" garantisi verir; exactly-once değildir. Tüketiciler idempotent olmak zorundadır.
- Kalıcı olarak yayınlanamayan bir outbox satırı kendi aggregate'inin sonraki event'lerini bekletir; backlog metriği (`messaging_outbox_pending`) ve `OutboxBacklogGrowing` alarmı vardır ([ADR-018](../adr/018-observability.md)).
- Kafka tüketici gecikmesi ve DLT sayacı Prometheus/Grafana'da izlenir (`KafkaConsumerLagHigh`, `EventsDeadLettered`); DLT içeriği hâlâ `scripts/dlt.sh` ile incelenir.
- Rezervasyonda `expires_at`/süre aşımı, `TRANSFER` hareketi, minimum stok uyarısı ve `CONSUMED` geçişi (Shipment, Milestone 5) henüz yok.
- Reconciliation job yok; defter toplamı ↔ bakiye kontrolü testlerde yapılır (`StockMovementRepository.totals`).
- Gateway'de yalnızca auth uçlarında hız sınırı var (Redis düşerse açık kalır); genel rate limiting ve circuit breaker henüz yok (production Ingress ek `limit-rps` uygular).
- `PREPARING`/`READY_FOR_SHIPMENT` operatör endpoint'leriyle ilerler (`order:prepare` izni); `SHIPPED`/`DELIVERED` Shipment
  event'lerinden gelir. Taşıyıcı ve araç bilgileri simülasyondur (sevk anında elle girilir); canlı konum sağlayıcısı yoktur.
- Sevkiyat kapasite kuralı basit bir simülasyondur (`shipment.max-total-quantity`, toplam miktar); gerçek taşıma planlaması yoktur.
- Teslimat başarısızlığı, iade ve sevkiyat bölme (birden çok sevkiyat/sipariş) yoktur: sipariş başına tek sevkiyat.
- MongoDB düşerse takip noktası ekleme ve teslim hızlıca `503` döner (durum değişmez), `GET /tracking` yalnızca yaşam döngüsüyle `degraded: true` döner; Order saga'sının geri kalanı etkilenmez.
- Depo eşleştirme yok: sipariş istemcinin verdiği `warehouseId`'yi kullanır; stok yetersizse sipariş `FAILED` olur (başka depoyu deneme yok).
- Order Service ürün/depo varlığını doğrulamaz; kullanılamaz depo/ürün Inventory tarafında `InventoryReservationFailed` olarak sonuçlanır.
- Sevkiyat başladıktan sonra iptal desteklenmez (ayrı iade süreci kapsam dışı).

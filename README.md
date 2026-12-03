# SmartLogistics

Perakende lojistiği için depo, stok, sipariş ve sevkiyat süreçlerini yöneten, event-driven mikroservis mimarili
portföy projesi. Tüm şirket, mağaza, depo ve ürün verileri kurgusaldır.

> **Durum:** Aktif geliştirme. Tamamlanan: **Milestone 0–5** (temel, Product/Warehouse/Gateway, altyapı, Inventory Core, Messaging Foundation, Order & Saga, Shipment).
> Tam tasarım ve yol haritası: [`SmartLogistics.md`](SmartLogistics.md). Henüz uygulanmayan hiçbir özellik
> tamamlanmış gibi sunulmaz — aşağıdaki tabloya bakın.

## Teknoloji
Java 21 · Spring Boot 4.2 · Spring Cloud Gateway 2026.0 · PostgreSQL 17 · MongoDB 7 · Flyway · Redis · Apache Kafka (KRaft) ·
RabbitMQ · Docker Compose · Testcontainers · springdoc-openapi
(Planlanan: Elasticsearch, Angular, Prometheus/Grafana/Jaeger, Kubernetes)

## Mimari
```mermaid
flowchart LR
    C[İstemci] --> GW[API Gateway :8080]
    GW --> PR[Product Service]
    GW --> WH[Warehouse Service]
    PR --> PG1[(product_db)]
    WH --> PG2[(warehouse_db)]
    GW --> IV[Inventory Service]
    GW --> OR[Order Service]
    OR --> PG4[(order_db)]
    OR -. OrderCreated .-> K[(Kafka)]
    K -. InventoryReserved/Failed .-> OR
    GW --> SH[Shipment Service]
    SH --> PG5[(shipment_db)]
    SH --> MG[(MongoDB)]
    K -. OrderConfirmed .-> SH
    SH -. ShipmentCreated/Dispatched/Delivered .-> K
    IV --> PG3[(inventory_db)]
    IV -. okuma cache .-> RD[(Redis)]
    PR -. event .-> K
    WH -. event .-> K
    IV -. event .-> K
    K -. product/warehouse event .-> IV
```
Her servis kendi PostgreSQL database'ine ve kullanıcısına sahiptir (database-per-service).
Ayrıntı: [`docs/architecture/overview.md`](docs/architecture/overview.md) ·
Kararlar: [`docs/adr`](docs/adr/README.md)

## Hızlı başlangıç
```bash
cp .env.example .env              # örnek değerleri değiştir
docker compose up -d --build      # altyapı + tüm servisler tek compose'ta
docker compose ps                 # hepsi healthy olmalı
./scripts/smoke-test.sh           # uçtan uca doğrulama
```
Gereksinimler: Docker Desktop, (testler/IDE için) Java 21. Ayrıntılar: [`docs/runbooks/local-development.md`](docs/runbooks/local-development.md)

| | Adres |
|---|---|
| API Gateway | http://localhost:8080 |
| Product Swagger UI | http://localhost:8081/swagger-ui.html |
| Warehouse Swagger UI | http://localhost:8082/swagger-ui.html |
| Inventory Swagger UI | http://localhost:8083/swagger-ui.html |
| Order Swagger UI | http://localhost:8084/swagger-ui.html |
| Shipment Swagger UI | http://localhost:8085/swagger-ui.html |
| RabbitMQ yönetim | http://localhost:15672 |

## API (Gateway üzerinden)
- `GET/POST /api/v1/products`, `GET/PUT/DELETE /api/v1/products/{id}` (DELETE = pasifleştirme)
- `GET/POST /api/v1/categories`, `GET/PUT /api/v1/categories/{id}`
- `GET/POST /api/v1/warehouses`, `GET/PUT /api/v1/warehouses/{id}`
- `GET/POST /api/v1/warehouses/{id}/locations`
- `GET /api/v1/inventory`, `GET /api/v1/inventory/{warehouseId}/{productId}`
- `POST /api/v1/inventory/adjustments` (IN / OUT / ADJUSTMENT; opsiyonel `Idempotency-Key` header'ı)
- `POST /api/v1/inventory/reservations` (siparişin tüm kalemleri ya hep ya hiç; `orderId` idempotency anahtarı)
- `POST /api/v1/inventory/reservations/{id}/release`, `POST /api/v1/inventory/orders/{orderId}/reservations/release`
- `GET /api/v1/inventory/movements` (stok hareket defteri)
- `POST /api/v1/orders` (`202 Accepted`, saga başlar; `Idempotency-Key` desteklenir), `GET /api/v1/orders`, `GET /api/v1/orders/{id}`
- `GET /api/v1/orders/{id}/status` (durum, saga adımı, geçiş geçmişi), `POST /api/v1/orders/{id}/cancel`
- `POST /api/v1/orders/{id}/prepare`, `POST /api/v1/orders/{id}/ready` (depo operatörü adımları)
- `GET/POST /api/v1/stores` (siparişi veren mağazalar)
- `GET /api/v1/shipments` (`status`, `orderId` filtreli), `GET /api/v1/shipments/{id}`
- `POST /api/v1/shipments/{id}/dispatch` (yalnızca sipariş hazırlandıktan sonra), `POST /api/v1/shipments/{id}/deliver`
- `GET /api/v1/shipments/{id}/tracking` (yaşam döngüsü + serbest takip noktaları + teslimat belgesi), `POST /api/v1/shipments/{id}/tracking`

Listeler `page`, `size`, `sort` (`createdAt,desc`) ve `q` aramasını destekler. Hatalar RFC 9457 Problem Details döner.

## Sipariş akışı (Saga)
Order Service süreci yönetir: sipariş → stok rezervasyonu → `CONFIRMED` → sevkiyat planlama → hazırlık → sevk → teslim (`DELIVERED`).
Yetersiz stokta `FAILED`, kullanıcı iptalinde stok serbest bırakma (compensation) → `CANCELLED`, sevkiyat oluşturulamazsa (ör. kapasite)
stok serbest bırakılıp `FAILED`. Cevap vermeyen servisler zaman aşımıyla kurtarılır. Diyagramlar:
[`docs/architecture/order-saga.md`](docs/architecture/order-saga.md) · Karar: [ADR-007](docs/adr/007-saga-orchestration.md)
```bash
# örnek (gateway üzerinden): sipariş ver, sonucu izle
curl -X POST localhost:8080/api/v1/orders -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"storeId":"<store>","warehouseId":"<warehouse>","items":[{"productId":"<product>","quantity":6,"unit":"PIECE"}]}'
curl localhost:8080/api/v1/orders/<id>/status
```

## Event'ler
Servisler domain event'lerini **Transactional Outbox** ile Kafka'ya yayınlar; tüketiciler **inbox** ile idempotenttir, hatalı
mesajlar `<topic>.DLT`'ye düşer. Event kataloğu ve sürümleme: [`docs/events`](docs/events/README.md) ·
Karar: [ADR-006](docs/adr/006-transactional-outbox-and-inbox.md) · DLT işletimi:
[`docs/runbooks/dead-letter-queue.md`](docs/runbooks/dead-letter-queue.md)
```bash
scripts/dlt.sh list                       # DLT'lerdeki mesaj sayıları
scripts/dlt.sh inspect product.events     # hata başlıklarıyla birlikte incele
scripts/dlt.sh replay product.events      # kontrollü replay
```

## Test
```bash
cd backend && ./mvnw verify       # Testcontainers (PostgreSQL, Redis, Kafka): Docker çalışıyor olmalı
```

## Yol haritası
| Milestone | Durum |
|---|---|
| 0 — Project Foundation | ✅ (GitHub repository ve LICENSE hariç) |
| 1 — Local Infrastructure & First Services | ✅ |
| 2 — Inventory Core | ✅ |
| 3 — Messaging Foundation (Outbox/Inbox) | ✅ |
| 4 — Order & Saga | ✅ |
| 5 — Shipment | ✅ |
| 6 — Identity & Notifications | ⏳ sıradaki |
| 7 — Search & Reporting | ⏳ |
| 8 — Angular Dashboard | ⏳ |
| 9 — Production Readiness | ⏳ |

## Bilinen kısıtlar
- Kimlik doğrulama/yetkilendirme henüz yok (Milestone 6); API'ler korumasızdır, yalnızca yerel kullanım içindir.
- RabbitMQ Compose'da çalışır fakat henüz kullanılmaz (Milestone 6); Redis yalnızca Inventory okuma cache'i.
- Inventory, ürün/depo kimliklerini henüz doğrulamada kullanmaz; referans tablolarını event'lerden besler (bkz. mimari özet).
- Depo seçimi istemcidedir (depo eşleştirme yok); sipariş başına tek sevkiyat; teslimat başarısızlığı/iade yok; taşıyıcı/araç simülasyondur.
- Operatör adımları (`prepare`, `ready`, `dispatch`, `deliver`) kimlik/rol denetimsizdir (Milestone 6).
- Mesajlaşma at-least-once'tır (exactly-once değil); izleme/metrik ve alarmlar Milestone 9'da.
- CI pipeline Milestone 9'da eklenecek.

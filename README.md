# SmartLogistics

Perakende lojistiği için depo, stok, sipariş ve sevkiyat süreçlerini yöneten, event-driven mikroservis mimarili
portföy projesi. Tüm şirket, mağaza, depo ve ürün verileri kurgusaldır.

> **Durum:** Aktif geliştirme. Tamamlanan: **Milestone 0–2** (temel, Product/Warehouse/Gateway, altyapı, Inventory Core).
> Tam tasarım ve yol haritası: [`SmartLogistics.md`](SmartLogistics.md). Henüz uygulanmayan hiçbir özellik
> tamamlanmış gibi sunulmaz — aşağıdaki tabloya bakın.

## Teknoloji
Java 21 · Spring Boot 4.2 · Spring Cloud Gateway 2026.0 · PostgreSQL 17 · Flyway · Redis · Apache Kafka (KRaft) ·
RabbitMQ · Docker Compose · Testcontainers · springdoc-openapi
(Planlanan: MongoDB, Elasticsearch, Angular, Prometheus/Grafana/Jaeger, Kubernetes)

## Mimari
```mermaid
flowchart LR
    C[İstemci] --> GW[API Gateway :8080]
    GW --> PR[Product Service]
    GW --> WH[Warehouse Service]
    PR --> PG1[(product_db)]
    WH --> PG2[(warehouse_db)]
    GW --> IV[Inventory Service]
    IV --> PG3[(inventory_db)]
    IV -. okuma cache .-> RD[(Redis)]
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

Listeler `page`, `size`, `sort` (`createdAt,desc`) ve `q` aramasını destekler. Hatalar RFC 9457 Problem Details döner.

## Test
```bash
cd backend && ./mvnw verify       # Testcontainers: Docker çalışıyor olmalı
```

## Yol haritası
| Milestone | Durum |
|---|---|
| 0 — Project Foundation | ✅ (GitHub repository ve LICENSE hariç) |
| 1 — Local Infrastructure & First Services | ✅ |
| 2 — Inventory Core | ✅ |
| 3 — Messaging Foundation (Outbox/Inbox) | ⏳ sıradaki |
| 4 — Order & Saga | ⏳ |
| 5 — Shipment | ⏳ |
| 6 — Identity & Notifications | ⏳ |
| 7 — Search & Reporting | ⏳ |
| 8 — Angular Dashboard | ⏳ |
| 9 — Production Readiness | ⏳ |

## Bilinen kısıtlar
- Kimlik doğrulama/yetkilendirme henüz yok (Milestone 6); API'ler korumasızdır, yalnızca yerel kullanım içindir.
- Kafka ve RabbitMQ Compose'da çalışır fakat henüz hiçbir servis tarafından kullanılmaz; Redis yalnızca Inventory okuma cache'i.
- Inventory, ürün/depo kimliklerini Product/Warehouse servislerine karşı doğrulamaz (bkz. mimari özet).
- Servisler henüz event yayınlamaz (Transactional Outbox: Milestone 3).
- CI pipeline Milestone 9'da eklenecek.

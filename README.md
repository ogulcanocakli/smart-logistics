# SmartLogistics

Perakende lojistiği için depo, stok, sipariş ve sevkiyat süreçlerini yöneten, event-driven mikroservis mimarili
portföy projesi. Tüm şirket, mağaza, depo ve ürün verileri kurgusaldır.

> **Durum:** Aktif geliştirme. Tamamlanan: **Milestone 0–9** (temel, Product/Warehouse/Gateway, altyapı, Inventory Core, Messaging Foundation, Order & Saga, Shipment, Identity & Notifications, Search & Reporting, Angular Dashboard, Production Readiness).
> Tam tasarım ve yol haritası: [`SmartLogistics.md`](SmartLogistics.md). Henüz uygulanmayan hiçbir özellik
> tamamlanmış gibi sunulmaz — aşağıdaki tabloya bakın.

## Teknoloji
Java 21 · Spring Boot 4.2 · Spring Cloud Gateway 2026.0 · PostgreSQL 17 · MongoDB 7 · Flyway · Redis · Apache Kafka (KRaft) ·
Elasticsearch · RabbitMQ · Docker Compose · Testcontainers · springdoc-openapi
Angular 22 · Angular Material · nginx
OpenTelemetry · Prometheus · Grafana · Jaeger · GitHub Actions · Kubernetes (Kustomize) · k6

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
    GW --> ID[Identity Service]
    ID --> PG6[(identity_db)]
    GW -. hız sınırı .-> RD
    GW --> NT[Notification Service]
    NT --> PG7[(notification_db)]
    K -. order events .-> NT
    NT -. görev .-> MQ[(RabbitMQ)]
    MQ -. worker .-> NT
    GW --> SE[Search Service]
    K -. product/order/shipment events .-> SE
    SE --> ES[(Elasticsearch)]
    GW --> RP[Reporting Service]
    K -. order/shipment/inventory/warehouse events .-> RP
    RP --> PG8[(reporting_db)]
```
Her servis kendi PostgreSQL database'ine ve kullanıcısına sahiptir (database-per-service).
Ayrıntı: [`docs/architecture/overview.md`](docs/architecture/overview.md) ·
Kararlar: [`docs/adr`](docs/adr/README.md)

## Hızlı başlangıç
```bash
cp .env.example .env              # örnek değerleri değiştir (yönetici parolası dahil)
./scripts/generate-jwt-keys.sh    # JWT imza anahtarları (secrets/jwt/, repoya girmez)
docker compose up -d --build      # altyapı + tüm servisler tek compose'ta
docker compose ps                 # hepsi healthy olmalı
./scripts/smoke-test.sh           # uçtan uca doğrulama (giriş yapar, güvenlik ve bildirim akışlarını dener)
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
| Identity Swagger UI | http://localhost:8086/swagger-ui.html |
| Notification Swagger UI | http://localhost:8087/swagger-ui.html |
| Search Swagger UI | http://localhost:8088/swagger-ui.html |
| Reporting Swagger UI | http://localhost:8089/swagger-ui.html |
| Elasticsearch | http://localhost:9200 (kimlik doğrulamalı) |
| RabbitMQ yönetim | http://localhost:15672 |
| Grafana (6 pano) | http://localhost:3000 (`admin` / `.env` → `GRAFANA_ADMIN_PASSWORD`) |
| Prometheus | http://localhost:9090 |
| Jaeger (iz arama) | http://localhost:16686 |

## Kimlik doğrulama ve yetki
Gateway dahil **tüm API'ler JWT ister** (yalnızca `login/refresh/logout` ve sağlık uçları açıktır). Karar ve sınırlar: [ADR-010](docs/adr/010-jwt-identity-and-authorization.md).
```bash
# ilk yönetici .env'deki IDENTITY_BOOTSTRAP_ADMIN_EMAIL / _PASSWORD ile oluşur
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"<admin>","password":"<parola>"}' | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/products
```
- Roller: `ADMIN`, `LOGISTICS_MANAGER`, `WAREHOUSE_OPERATOR`, `STORE_OPERATOR`, `REPORT_VIEWER`; servisler rolü değil **izni** kontrol eder (`inventory:adjust`, `order:cancel`, …).
- Mağaza operatörü yalnızca kendi mağazasının sipariş/sevkiyatını görür (başka mağazanın kaynağı `404`).
- Access token 15 dk (RS256), refresh token 7 gün, her kullanımda döner; yeniden kullanım oturumu iptal eder. 5 hatalı girişte hesap 15 dk kilitlenir.
- `POST /api/v1/auth/login|refresh|logout` (IP başına hız sınırlı), `GET /api/v1/auth/me`, `POST /api/v1/auth/password`
- `GET/POST /api/v1/users`, `PUT /api/v1/users/{id}/roles`, `POST /api/v1/users/{id}/activate|deactivate|password`, `GET /api/v1/roles` (yalnızca `ADMIN`)

## Bildirimler
Sipariş olayları (`OrderCreated/Failed/Cancelled/Shipped/Delivered`) aboneliklere göre bildirim görevine dönüşür; görevler RabbitMQ üzerinden
worker'a gider (retry, DLQ, mock e-posta). Mimari: [ADR-014](docs/adr/014-notification-delivery-pipeline.md) · İşletim:
[`docs/runbooks/notifications.md`](docs/runbooks/notifications.md)
- `GET/POST /api/v1/notifications` (görevler; `POST` elle e-posta görevi kuyruğa alır), `GET /api/v1/notifications/{id}`, `POST /api/v1/notifications/{id}/retry`
- `GET/POST /api/v1/notifications/subscriptions`, `DELETE /api/v1/notifications/subscriptions/{id}`, `GET /api/v1/notifications/templates`
- `GET /api/v1/notifications/inbox`, `POST /api/v1/notifications/inbox/{id}/read` (kullanıcının kendi uygulama içi bildirimleri)

## Gözlemlenebilirlik, CI/CD, Kubernetes (Milestone 9)
- **Gözlemlenebilirlik:** Grafana'da 6 pano, Prometheus'ta 8 uyarı, Jaeger'da gateway'den Kafka tüketicilerine uzanan tek iz, JSON loglar (`traceId`, `correlationId`, `eventId`).
  Metrik/sağlık uçları ayrı yönetim portundadır (hosta yayınlanmaz). Runbook: [`docs/runbooks/observability.md`](docs/runbooks/observability.md) · [ADR-018](docs/adr/018-observability.md)
- **CI:** `.github/workflows/` (derleme + test, imaj + Trivy, CodeQL, gece E2E; action'lar SHA'ya sabit) · [ADR-019](docs/adr/019-ci-and-image-build.md). *Henüz bir GitHub deposunda çalıştırılmadı.*
- **Kubernetes:** `infrastructure/kubernetes` (Kustomize, Pod Security `restricted`, varsayılan-reddet NetworkPolicy, HPA/PDB, TLS'li Ingress) · [README](infrastructure/kubernetes/README.md) · [ADR-020](docs/adr/020-kubernetes-deployment.md). *Yalnızca statik doğrulandı, canlı kümede denenmedi.*
- **Testler:** olay ve REST/yetki **sözleşme testleri**, yük/eşzamanlılık testi (`scripts/load/run.sh`: 60 eşzamanlı sipariş, 10 stok → fazla satış yok).
- **Güvenlik incelemesi:** [`docs/security/review-milestone-9.md`](docs/security/review-milestone-9.md) · diyagramlar: [`docs/architecture/production-readiness.md`](docs/architecture/production-readiness.md)

## Yönetim paneli (Angular)
`docker compose up -d --build` sonrası **http://localhost:4200** (giriş: `.env` → `IDENTITY_BOOTSTRAP_ADMIN_EMAIL/PASSWORD`). Dashboard, ürün/depo/mağaza/stok, sipariş (saga takibi), sevkiyat ve kullanıcı yönetimi;
yetkiye göre değişen menü, onay diyalogları, hata/yükleniyor/boş durumları. Access token bellekte tutulur, panel API'ye aynı origin üzerinden nginx proxy ile gider (CORS yok), sıkı CSP uygulanır
([ADR-017](docs/adr/017-angular-admin-dashboard.md)). Çalıştırma/test: [`docs/runbooks/frontend.md`](docs/runbooks/frontend.md) (`npm test`, `npm run e2e`).
Gateway host portu varsayılan 8080'dir; çakışırsa `.env` → `GATEWAY_PORT`.

## Arama ve raporlar
Arama indeksleri ve rapor tabloları **türetilmiş veridir**: yalnızca Kafka olaylarından beslenir ve silinirse olaylardan yeniden kurulur
([ADR-015](docs/adr/015-search-projection-and-rebuild.md), [ADR-016](docs/adr/016-reporting-read-model.md)). İşletim:
[`docs/runbooks/search-and-reporting.md`](docs/runbooks/search-and-reporting.md). Veri nihayetinde tutarlıdır (olay → indeks gecikmesi saniyeler; dashboard `dataAsOf` gösterir).
```bash
curl -H "Authorization: Bearer $TOKEN" 'localhost:8080/api/v1/search/products?q=lapt'          # ad önekli/yazım hatası toleranslı, SKU, barkod
curl -H "Authorization: Bearer $TOKEN" 'localhost:8080/api/v1/search/orders?status=DELIVERED&from=2026-12-01T00:00:00Z'
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/reports/dashboard
```
- `GET /api/v1/search/products` (`q`, `categoryId`, `active`, `unit`), `/search/orders` (`q`, `status`, `storeId`, `warehouseId`, `productId`, `from`, `to`), `/search/shipments` (`q`, `status`, `storeId`, `warehouseId`, `orderId`, `from`, `to`)
  — `search:read`; mağaza operatörü yalnızca kendi mağazasının sipariş/sevkiyatını bulur
- `POST/GET /api/v1/search/admin/rebuild` (indeksleri Kafka'dan yeniden oluştur; kesintisiz, alias atomik taşınır), `GET /api/v1/search/admin/indices` — yalnızca `ADMIN`
- `GET /api/v1/reports/dashboard`, `/reports/orders/status`, `/reports/orders/daily?from&to`, `/reports/stock/warehouses`, `/reports/shipments/performance?from&to` — `report:read`
  (ADMIN, LOGISTICS_MANAGER, REPORT_VIEWER)
- `POST/GET /api/v1/reports/admin/rebuild` — yalnızca `ADMIN` (read model yerinde yeniden kurulur; süresince dashboard `rebuilding: true`)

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
| 0 — Project Foundation | ✅ |
| 1 — Local Infrastructure & First Services | ✅ |
| 2 — Inventory Core | ✅ |
| 3 — Messaging Foundation (Outbox/Inbox) | ✅ |
| 4 — Order & Saga | ✅ |
| 5 — Shipment | ✅ |
| 6 — Identity & Notifications | ✅ |
| 7 — Search & Reporting | ✅ |
| 8 — Angular Dashboard | ✅ |
| 9 — Production Readiness | ✅ (CI ve Kubernetes manifest'leri henüz canlı ortamda çalıştırılmadı; bkz. aşağıdaki bölüm) |

## Bilinen kısıtlar
- Access token anında iptal edilemez (en çok 15 dk); tek imza anahtarı (JWKS/`kid` yok, anahtar döndürmek herkesi çıkarır); MFA, self-servis kayıt ve parola sıfırlama e-postası yok.
- `public-docs: true` (Swagger kimliksiz) yalnızca yerel geliştirme içindir; üretimde kapatılmalıdır. Gateway hız sınırlayıcısı Redis düşerse açık kalır.
- Arama/rapor nihayetinde tutarlıdır; olaylar Kafka'da **sınırsız saklanır** (yeniden oluşturma için; yerel geliştirme), derin sayfalama yok (10 000 pencere), `PREPARING` durumu olay üretmediğinden görünmez.
  Raporlama yeniden oluşturması yerindedir (süresince dashboard kısmi). Rebuild durumu bellektedir (tek örnek).
- Bildirimler at-least-once'tır (nadir kopya e-posta mümkün); e-posta adaptörü mock'tur (gerçek gönderim yok); DLQ mesajları otomatik tüketilmez.
- Redis Inventory okuma cache'i ve gateway hız sınırı için kullanılır.
- Inventory, ürün/depo kimliklerini henüz doğrulamada kullanmaz; referans tablolarını event'lerden besler (bkz. mimari özet).
- Depo seçimi istemcidedir (depo eşleştirme yok); sipariş başına tek sevkiyat; teslimat başarısızlığı/iade yok; taşıyıcı/araç simülasyondur.
- Mesajlaşma at-least-once'tır (exactly-once değil); izleme/metrik ve alarmlar Milestone 9'da.
- CI pipeline Milestone 9'da eklenecek.

## Lisans
[MIT](LICENSE) © 2026 Oğulcan Ocaklı

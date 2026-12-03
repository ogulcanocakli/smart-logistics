# Mimari özet (güncel durum)

Hedef mimari için bkz. kök dizindeki `SmartLogistics.md`. Bu sayfa **şu an gerçekten çalışan** parçaları gösterir.

```mermaid
flowchart LR
    C[İstemci] --> GW[gateway-service :8080]
    GW --> PR[product-service :8081]
    GW --> WH[warehouse-service :8082]
    PR --> PG[(PostgreSQL<br/>product_db)]
    WH --> PG2[(PostgreSQL<br/>warehouse_db)]
    K[(Kafka)]:::idle
    R[(RabbitMQ)]:::idle
    RD[(Redis)]:::idle
    classDef idle stroke-dasharray: 4 4,opacity:0.6
```

Kesik çizgili bileşenler Docker Compose'da ayakta ama henüz hiçbir servis tarafından kullanılmıyor
(Redis → Milestone 2, Kafka → Milestone 3, RabbitMQ → Milestone 6).

## Tamamlanan (Milestone 0–1)
- Gateway: route'lar, CORS, `X-Correlation-Id`, `Location` header yeniden yazımı.
- Product / Warehouse: CRUD, Flyway, Problem Details, OpenAPI, Testcontainers testleri.
- Servis başına ayrı PostgreSQL database + kullanıcı.

## Bilinen kısıtlar
- Kimlik doğrulama yok (Milestone 6). Gateway şu an herkese açık route'lar sunar.
- Product/Warehouse event üretmez (outbox: Milestone 3).
- Gateway'de rate limiting ve circuit breaker henüz yok.

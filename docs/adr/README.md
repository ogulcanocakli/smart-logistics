# Architecture Decision Records

Her ADR: **Context · Decision · Alternatives considered · Consequences · Status**.

| ADR | Konu | Durum |
|---|---|---|
| [001](001-monorepo.md) | Monorepo seçimi | Accepted |
| [002](002-microservices-database-per-service.md) | Microservices ve database-per-service | Accepted |
| [003](003-java-spring-boot-platform.md) | Java / Spring Boot platformu ve sürümler | Accepted |
| [004](004-kafka-domain-events.md) | Kafka'nın domain event altyapısı olması | Accepted |
| [005](005-rabbitmq-background-tasks.md) | RabbitMQ'nun background task altyapısı olması | Accepted |
| [006](006-transactional-outbox-and-inbox.md) | Transactional Outbox, Inbox ve mesajlaşma güvenilirliği | Accepted |
| [007](007-saga-orchestration.md) | Saga orchestration | Accepted |
| [008](008-inventory-concurrency-control.md) | Inventory concurrency kontrolü | Accepted |
| [009](009-postgresql-and-mongodb-boundaries.md) | PostgreSQL ve MongoDB veri sınırları | Accepted |
| [010](010-jwt-identity-and-authorization.md) | JWT / identity, rol-izin yetkilendirmesi ve katmanlı güvenlik | Accepted |
| 011 | Observability standardı | [ADR-018](018-observability.md) ile karşılandı |
| 012 | Kubernetes deployment stratejisi | [ADR-020](020-kubernetes-deployment.md) ile karşılandı |
| [013](013-shared-messaging-library.md) | Paylaşılan mesajlaşma kütüphanesi | Accepted |
| [014](014-notification-delivery-pipeline.md) | Bildirim teslimat hattı (Kafka → tablo → RabbitMQ → worker) | Accepted |
| [015](015-search-projection-and-rebuild.md) | Arama indeksi bir projection'dır ve Kafka'dan yeniden oluşturulabilir | Accepted |
| [016](016-reporting-read-model.md) | Raporlama, olaylardan beslenen PostgreSQL read model'idir | Accepted |
| [017](017-angular-admin-dashboard.md) | Angular paneli: bellekte access token, aynı-origin nginx proxy, sıkı CSP | Accepted |
| [018](018-observability.md) | Gözlemlenebilirlik: OTLP trace, Prometheus, JSON log; outbox üzerinden kopmayan iz | Accepted |
| [019](019-ci-and-image-build.md) | CI hattı ve imaj: sabitlenmiş action'lar, jlink'li küçük çalışma zamanı, tarama | Accepted |
| [020](020-kubernetes-deployment.md) | Kubernetes: Kustomize, kısıtlı Pod güvenliği, varsayılan-reddet NetworkPolicy | Accepted |

# Üretim hazırlığı: gözlemlenebilirlik, CI/CD ve Kubernetes (Milestone 9)

Kararlar: [ADR-018](../adr/018-observability.md) (gözlemlenebilirlik), [ADR-019](../adr/019-ci-and-image-build.md) (CI ve imaj), [ADR-020](../adr/020-kubernetes-deployment.md) (Kubernetes).
Runbook: [observability.md](../runbooks/observability.md). Güvenlik incelemesi: [review-milestone-9.md](../security/review-milestone-9.md).

## 1. Gözlemlenebilirlik veri akışı

```mermaid
flowchart LR
    subgraph SVC["10 Spring servisi (her biri)"]
        APP[uygulama :8080-8089]
        MGMT[yönetim portu :9090<br/>/actuator/prometheus, /health]
    end
    APP -- "OTLP/HTTP trace (4318)" --> J[Jaeger]
    MGMT -- "pull, 15 sn" --> P[Prometheus]
    RMQ[RabbitMQ :15692] -- "pull" --> P
    P --> G[Grafana<br/>6 pano]
    J --> G
    APP -- "JSON log (stdout)" --> L[(konteyner günlükleri<br/>docker logs / kubectl logs)]
    P -- "8 uyarı kuralı" --> A[Prometheus Alerts]
    classDef ext fill:#eee,stroke:#999
    class L,A ext
```
Yönetim portu hosta/dış ağa yayınlanmaz; yalnızca Prometheus erişir. Log alanları: `timestamp, level, service, environment, traceId, spanId, correlationId, eventId, message`.

## 2. Bir siparişin izi: outbox üzerinden kopmayan trace

```mermaid
sequenceDiagram
    autonumber
    participant UI as Panel
    participant GW as gateway
    participant OR as order-service
    participant DB as order_db (outbox_events)
    participant RL as outbox relay
    participant K as Kafka
    participant IV as inventory-service
    UI->>GW: POST /api/v1/orders  (traceparent üretilir)
    GW->>OR: aynı iz devam eder (HTTP)
    OR->>DB: sipariş + outbox satırı (trace_context = traceparent) — tek transaction
    OR-->>UI: 202 Accepted
    RL->>DB: yayınlanmamış satırı al
    RL->>K: OrderCreated + traceparent BAŞLIĞI (satırdaki bağlamdan)
    K->>IV: tüketici izi başlıktan sürdürür ("order.events process")
    IV->>DB: rezervasyon + outbox (aynı iz)
    Note over GW,IV: Jaeger'da gateway → order → inventory → shipment → ... tek ağaç
```

## 3. Kubernetes topolojisi

```mermaid
flowchart TB
    U[Kullanıcı] -- "HTTPS (TLS + HSTS)" --> ING[Ingress<br/>ingress-nginx]
    subgraph NS["namespace smartlogistics — Pod Security: restricted, NetworkPolicy: varsayılan-reddet"]
        FE[admin-dashboard<br/>nginx, 2+ kopya]
        GW[gateway-service<br/>2+ kopya, HPA]
        subgraph APPS["iş servisleri (2+ kopya, HPA, PDB)"]
            S[product · warehouse · inventory · order<br/>shipment · identity · notification<br/>search · reporting]
        end
        subgraph MON["izleme"]
            PR[Prometheus]
            GR[Grafana]
            JG[Jaeger]
        end
    end
    subgraph INFRA["altyapı (üretimde yönetilen servis / operatör; dev overlay'de StatefulSet)"]
        PGX[(PostgreSQL)]
        KFX[(Kafka)]
        RBX[(RabbitMQ)]
        RDX[(Redis)]
        MGX[(MongoDB)]
        ESX[(Elasticsearch)]
    end
    ING -- "yalnızca 8080" --> FE
    FE -- "/api (aynı origin)" --> GW
    GW -- "8081-8089" --> S
    S -- "yalnızca port: 5432 9092 6379 5672 27017 9200" --> INFRA
    PR -- "9090 (pod keşfi)" --> S
    S -- "4318 OTLP" --> JG
    GR --> PR
    GR --> JG
```
Dışarıya yalnızca panel açılır; gateway ve servisler Ingress'te yoktur.

## 4. CI/CD hattı

```mermaid
flowchart LR
    PR[Pull request / push main] --> BE[backend<br/>mvnw verify<br/>birim + Testcontainers]
    PR --> FE[frontend<br/>Vitest · ng build · npm audit]
    PR --> CF[config<br/>compose · Prometheus · K8s kubeconform · ShellCheck]
    PR --> IM[10 + 1 imaj derle<br/>Trivy: CRITICAL kırar]
    PR --> RS[repo taraması<br/>sır · bağımlılık · yapılandırma]
    PR --> CQ[CodeQL<br/>Java · TS]
    N[gece / elle] --> E2E[tam yığın E2E<br/>compose + smoke + tarayıcı]
    D[Dependabot haftalık] --> PR
```
Not: Hat henüz bir GitHub deposunda çalıştırılmadı (depo oluşturulmadı); yapılandırma `actionlint` ile doğrulandı.

## 5. Dayanıklılığı kanıtlayan testler
| Alan | Test | Konum |
|---|---|---|
| Eşzamanlı sipariş son stoğu aşamaz (blueprint #3) | `InventoryConcurrencyIntegrationTest` + canlı yük testi (60 sipariş / 10 stok) | `inventory-service`, `scripts/load/order-race.js` |
| Olay sözleşmesi (üretici + tolerant tüketici) | `EventContractTest` (24 payload altın dosyası) | `shared/messaging` |
| REST + yetki sözleşmesi | `*SecurityIntegrationTest.restAndPermissionContractIsStable` (9 servis, `contracts/rest.txt`) | her servis |
| Trace sürekliliği / başlık doğrulaması | `TraceContextPropagationTest` | `shared/messaging` |

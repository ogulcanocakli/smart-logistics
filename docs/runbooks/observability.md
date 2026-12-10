# Runbook: Gözlemlenebilirlik (metrik, iz, log)

Tasarım: [ADR-018](../adr/018-observability.md). Yapılandırma: `infrastructure/monitoring/`, `shared/observability`.

## Adresler (yalnızca yerel, `127.0.0.1`)
| Araç | Adres | Giriş |
|---|---|---|
| Grafana (6 pano, "SmartLogistics" klasörü) | http://localhost:3000 | `admin` / `.env` → `GRAFANA_ADMIN_PASSWORD` |
| Prometheus (hedefler, uyarılar) | http://localhost:9090 (`/targets`, `/alerts`) | yok |
| Jaeger (iz arama) | http://localhost:16686 | yok |

Servislerin metrik/sağlık ucu **ayrı yönetim portundadır** (`9090`, yalnızca Docker ağında; hosta yayınlanmaz). Hostta okumak için:
```bash
docker compose exec order-service wget -qO- http://127.0.0.1:9090/actuator/prometheus | head
docker compose exec order-service wget -qO- http://127.0.0.1:9090/actuator/health/readiness
```

## Bir siparişi baştan sona izle
1. Jaeger → Service: `gateway-service` → Operation: `http post` → *Find Traces*. Bir iz **gateway → order-service → (Kafka) inventory / shipment / reporting / search / notification** span'larını tek ağaçta gösterir.
   Kafka tüketici span'ları `order.events process`, `inventory.events process` gibi adlanır.
2. Aynı isteğin loglarını `traceId` (veya `correlationId`) ile bul:
   ```bash
   docker compose logs --no-log-prefix order-service inventory-service | grep '"traceId":"<TRACE_ID>"'
   ```
   Yanıttaki `X-Correlation-Id` başlığı da aynı akışın tüm servislerdeki loglarında `correlationId` olarak geçer.
3. Olay düzeyinde sorun için log satırındaki `eventId` ile outbox/inbox/DLT kayıtlarını eşleştir ([dead-letter-queue.md](dead-letter-queue.md)).

Log alanları: `timestamp, level, service, environment, traceId, spanId, correlationId, eventId, message` (JSON; `jq` ile süzülür:
`docker compose logs --no-log-prefix order-service | jq -c 'select(.level=="ERROR")'`).

## Panolar
| Pano | Ne gösterir | Önce bakılacak |
|---|---|---|
| 1. Platform health | Servis ayakta mı, istek hızı, 5xx oranı, DLT, outbox backlog | "Services up" 0 → o servis kapalı |
| 2. JVM & resources | Heap, GC, thread, CPU, DB havuzu | Heap/max > %90, havuzda `pending` > 0 |
| 3. Kafka & RabbitMQ | Tüketici gecikmesi, outbox/inbox, DLT, RabbitMQ kuyruk derinliği | Lag sürekli artıyor → tüketici yavaş/duruyor |
| 4. Order flow | Oluşturma/teslim hızı, tamamlanma süresi, sipariş API gecikmesi | p95 tamamlanma süresi aşırı artıyor |
| 5. Inventory & reservations | Rezervasyon sonuçları ve başarısızlık oranı | `insufficient_stock` oranı beklenmedik yükseliyor |
| 6. API latency & errors | p50/p95/p99, durum sınıfı, gateway 401/403/429, en yavaş uçlar | Belirli bir `uri` yavaşladı mı |

Panolar dosyadan yüklenir (`allowUiUpdates: false`): kalıcı değişiklik `infrastructure/monitoring/grafana/dashboards/*.json` üzerinden yapılır, arayüzdeki düzenleme yeniden başlatmada kaybolur.

## Uyarılar (Prometheus → *Alerts*)
| Uyarı | Anlamı | Ne yapmalı |
|---|---|---|
| `ServiceDown` | Servisin metrikleri 1 dk'dır çekilemiyor | `docker compose ps`, `docker compose logs <servis>` |
| `HighHttpErrorRate` | 5 dk'lık 5xx oranı > %5 | İlgili servisin loglarında `level=ERROR`, Jaeger'da hatalı izler |
| `OutboxBacklogGrowing` | Outbox'ta >100 yayınlanmamış olay | Kafka erişilebilir mi (`docker compose ps kafka`); relay logları `Outbox relay` |
| `EventsDeadLettered` | DLT'ye mesaj düştü | [dead-letter-queue.md](dead-letter-queue.md): `scripts/dlt.sh list` |
| `KafkaConsumerLagHigh` | Tüketici >1000 kayıt geride | Tüketici hatası/yavaşlığı; `kafka-consumer-groups ... --describe` |
| `RabbitMQQueueBacklog` | Bir kuyrukta >500 bekleyen mesaj | Bildirim işçisi tıkalı mı ([notification-service](../architecture/overview.md)) |
| `HikariPoolSaturated` | DB bağlantı havuzu >%90 | Yavaş sorgu/yoğun yük; havuz boyutu |
| `JvmHeapNearLimit` | Heap >%90 | Bellek sızıntısı/yetersiz limit |

Uyarı bildirimi yoktur (Alertmanager kurulu değil); üretimde Alertmanager (e-posta/Slack) bağlanmalıdır.

## Sık sorunlar
| Belirti | Neden / çözüm |
|---|---|
| Prometheus `/targets`'ta servis `down` (404) | `management.endpoints.web.exposure.include` içinde `prometheus` yok |
| Prometheus `/targets`'ta `down` (connection refused) | Servis henüz açılmadı ya da `MANAGEMENT_SERVER_PORT=9090` verilmemiş (compose `x-observability-env`) |
| Jaeger'da yeni servis yok | `MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED=true` ve endpoint `http://jaeger:4318/v1/traces` mi; ayrıca örnekleme (`TRACING_SAMPLING_PROBABILITY`) 0 olabilir |
| İz tek servise kadar uzanıyor, Kafka sonrası kopuyor | Olay, `trace_context` sütunu eklenmeden önce yazılmış olabilir (eski satır) ya da örnekleme kapalı; yeni bir istek deneyin |
| Jaeger loglarında `traces export: exporter export timeout` | Jaeger'ın kendi iç telemetrisi (kendi OTLP uç noktasına) — uygulama izlerini etkilemez, yok sayılabilir |
| Grafana panelinde "No data" | O olay henüz oluşmadı (ör. hiç DLT yok → sayaç yok) ya da zaman aralığı çok dar; Prometheus'ta sorguyu doğrudan çalıştırın |
| Loglar düz metin | `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash` yalnızca compose/K8s'te verilir; IDE'de bilinçli olarak düz metindir |
| Grafana açılmıyor / `GRAFANA_ADMIN_PASSWORD` hatası | `.env` içinde `GRAFANA_ADMIN_PASSWORD` tanımlı olmalı (`.env.example`) |

## Bilinen sınırlar
Jaeger izleri bellektedir (yeniden başlatmada silinir); Prometheus saklama 7 gün; Alertmanager yok; Kafka broker metrikleri (yalnızca istemci tarafı tüketici gecikmesi) ve Elasticsearch/PostgreSQL dışa aktarıcıları (exporter) yok.

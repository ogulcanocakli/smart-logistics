# ADR-018: Gözlemlenebilirlik — OTLP trace, Prometheus metrik, JSON log; outbox üzerinden kopmayan iz

**Status:** Accepted (Milestone 9)

## Context
Dağıtık bir akışta (sipariş → stok → sevkiyat → teslim) sorunu bulmak için üç sinyal gerekir: **metrik** (ne kadar, ne hızda), **iz** (hangi servis ne kadar sürdü) ve **log** (ne oldu).
Blueprint §20 yapılandırılmış log alanlarını, Prometheus metriklerini, 6 Grafana panosunu ve Gateway'den Inventory/Shipment'a uzanan bir Jaeger izini ister.
Asenkron akış, izi doğal olarak kırar: olay veritabanındaki **outbox**'a yazılır, ayrı bir thread (relay) Kafka'ya gönderir.

## Decision

**Trace — OpenTelemetry (OTLP/HTTP) → Jaeger.** Servisler `spring-boot-starter-opentelemetry` (Micrometer Tracing → OTel köprüsü) ile iz üretir ve doğrudan Jaeger'a OTLP/HTTP (4318) ile gönderir.
Ayrı bir OTel Collector **yoktur**: Jaeger v2 OTLP'yi doğrudan kabul eder ve bu ölçekte ek bir hareketli parça kazanım getirmez (çoklu arka uç, tail sampling gerektiğinde Collector eklenir).
İz örnekleme oranı yapılandırılabilir (`TRACING_SAMPLING_PROBABILITY`; yerelde 1.0, üretimde düşürülür). Jaeger bellek içi depo kullanır: izler kalıcı değildir (yerel).

**Outbox üzerinden iz sürekliliği.** Olay, isteğin span'i içinde outbox'a yazılırken geçerli `traceparent` (W3C) satırdaki yeni `trace_context` sütununa kaydedilir. Relay (istekten bağımsız thread) olayı Kafka'ya yazarken bu değeri `traceparent`
**başlığı** olarak ekler; tüketicideki Kafka gözlemi (`spring.kafka.listener.observation-enabled`) izi bu başlıktan sürdürür. Böylece `POST /orders` → `OrderCreated` → Inventory rezervasyonu → `InventoryReserved` → Order → Shipment
tek izde görünür. `KafkaTemplate` gözlemi **kapalıdır** (relay'in kendi başlığını ezmesin). Başlık yazılmadan önce biçimi doğrulanır (bozuk/enjeksiyon içeren değer atılır). Sütun nullable'dır: eski satırlar ve izsiz olaylar etkilenmez.

**Metrik — Prometheus (pull).** Her servis `/actuator/prometheus` sunar; HTTP gecikme histogramları açıktır. Özel metrikler:
`messaging_outbox_pending` (backlog), `messaging_outbox_published_total` / `_publish_failures_total`, `messaging_dlt_records_total{topic}` (DLQ), `messaging_inbox_duplicates_total{consumer}`,
`orders_completion_duration_seconds` (siparişten teslime), `inventory_reservations_total{outcome}` (rezervasyon başarısızlık oranı). Kafka tüketici gecikmesi Kafka istemci metriklerinden,
RabbitMQ kuyruk derinliği RabbitMQ'nun yerleşik Prometheus eklentisinden (15692) gelir. Etiketler düşük kardinalitelidir (olay/sipariş kimliği asla etiket değildir).

**Metrik ucu uygulama portunda değil, ayrı yönetim portundadır.** `management.server.port=9090`: yalnızca Docker ağında/pod ağında erişilir, hosta yayınlanmaz. Bu porttan gelen istekler kimliksiz kabul edilir
(Prometheus JWT taşımaz); uygulama portundan `/actuator/**` (health/info hariç servislerde, gateway'de hiç) kapalıdır. Sonuç: **dış kapıdan (gateway 8080) metrik/health okunamaz**; smoke test bunu doğrular.
Sağlık probları da 9090'dan yapılır.

**Log — JSON, korelasyonlu.** Compose/Kubernetes'te `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash` (Spring Boot yerleşik yapılandırılmış log; ek kütüphane yok). Alanlar:
`timestamp`, `level`, `service`, `environment`, `traceId`, `spanId`, `correlationId`, `eventId`, `message` (+ `causationId`). `traceId/spanId` Micrometer'dan, `correlationId` Gateway'den gelen başlıktan,
`eventId` tüketicide işlenen olayın kimliğinden MDC'ye yazılır. Loglara token, parola veya kişisel veri yazılmaz (önceki milestone kuralı sürer). Yerelde (IDE) okunur düz metin kalır.

**Pano ve uyarılar kod olarak.** `infrastructure/monitoring/`: Prometheus scrape + 8 uyarı kuralı, Grafana datasource/pano provisioning (6 pano JSON olarak repoda; arayüzden düzenlenemez, değişiklik git'ten gelir).
Grafana yönetici parolası `.env`'den zorunludur (varsayılan parola yok), anonim erişim kapalıdır; tüm portlar `127.0.0.1`'dedir.

**Varsayılanlar tek yerde.** `shared/observability` içindeki `ObservabilityDefaultsPostProcessor` en düşük öncelikli varsayılanları sağlar (OTLP export kapalı, Kafka gözlem ayarları, log alan adları): IDE/test çalıştırmaları
toplayıcı olmadan sessiz kalır; compose/Kubernetes ortam değişkenleriyle açar.

## Alternatives considered
- **Ayrı OTel Collector:** gelecekte tail-sampling/çoklu arka uç için uygun; şimdi gereksiz karmaşıklık.
- **Metrikleri uygulama portundan, JWT ile sunmak:** Prometheus'a token dağıtımı ve yenilemesi gerekir; ayrı iç port daha basit ve dar bir yüzey.
- **Kafka başlığına iz taşımayı `KafkaTemplate` gözlemine bırakmak:** relay'de aktif span yoktur, yeni bir kök iz başlatır ve asıl iz kopar.
- **İz bağlamını olay zarfına (payload) koymak:** olay sözleşmesini (yayımlanmış, sürümlü) değiştirir; başlık taşıma katmanıdır, sözleşme değildir.
- **Loki/ELK ile merkezi log:** kapsam dışı; JSON loglar stdout'ta olduğundan her toplayıcı bağlanabilir.

## Consequences
- (+) Bir siparişin yolculuğu Jaeger'da tek izde, ilgili loglar `traceId` ile bulunur; panolar ve uyarılar `docker compose up` ile hazırdır.
- (+) Outbox backlog ve DLT sayacı, "olay kayboldu mu?" sorusunu metrikle yanıtlar.
- (−) Her servis şemasında yeni bir `trace_context` sütunu (7 servis, geriye uyumlu migration).
- (−) Jaeger izleri bellektedir; yeniden başlatmada kaybolur. Metrik saklama 7 gündür (yerel).
- (−) Yönetim portu kimliksizdir: koruma ağ izolasyonuna dayanır (Kubernetes'te NetworkPolicy, ADR-020).
- (−) Uyarılar Alertmanager olmadan yalnızca Prometheus'ta görünür; bildirim kanalı üretim işidir.

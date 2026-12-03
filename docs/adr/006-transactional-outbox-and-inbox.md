# ADR-006: Transactional Outbox, Inbox ve mesajlaşma güvenilirliği

**Status:** Accepted

## Context
Bir servis veritabanına yazıp ardından Kafka'ya publish ederken iki ayrı sistem arasında atomik işlem yoktur:
commit başarılı olup publish başarısız olabilir (event kaybolur) ya da publish başarılı olup commit başarısız olabilir
(hayalet event). Tüketici tarafında Kafka at-least-once teslim eder; aynı mesaj birden çok kez gelebilir.

## Decision

### Üretici: Transactional Outbox
1. Domain değişikliği ve event, **aynı DB transaction'ında** yazılır (`outbox_events`). Commit olursa event kesin vardır, rollback olursa hiç yoktur.
   `OutboxEventPublisher` aktif transaction yoksa istisna fırlatır (yanlışlıkla transaction dışı publish edilemez).
2. **Relay** (`OutboxRelay`, zamanlanmış) yayınlanmamış satırları okur ve Kafka'ya gönderir. Satır, **broker onayı (acks=all) alındıktan sonra**
   `published_at` ile işaretlenir. Onay alınamazsa `attempt_count` artırılır ve **üstel backoff** (1 sn → 30 sn tavan) ile tekrar denenir.
3. **Çoklu instance:** satırlar `SELECT ... FOR UPDATE SKIP LOCKED` ile alınır. Kilitli satırlar atlanır; böylece bir relay instance'ı başka bir instance'ın (veya çöküp kilidi bekleyen bir transaction'ın) tuttuğu satır yüzünden **bloklanmaz**, diğer event'ler akmaya devam eder. (Tekrar yayını engelleyen ayrı bir katman yoktur: PostgreSQL kilit bekleyen sorguyu kilit açılınca yeniden değerlendirir ve yayınlanmış satırı atlar; asıl koruma satırın `published_at` ile işaretlenmesidir. Yine de at-least-once garantisi gereği tüketiciler idempotent olmalıdır.)
4. **Sıra:** aynı aggregate'in daha eski yayınlanmamış satırı varsa (başarısız, backoff'ta ya da başka instance'ta kilitli) sonraki satır alınmaz
   (`NOT EXISTS`, `seq` sırası). Kafka key'i aggregate ID olduğundan aggregate bazında sıra korunur. Başarısız bir event yalnızca kendi aggregate'inin
   sonrakilerini bekletir; diğer aggregate'ler akmaya devam eder.
5. **Garanti: at-least-once.** Kafka ack'i alındıktan sonra, commit'ten önce servis çökerse satır tekrar gönderilir → tüketiciler idempotent olmalıdır.
6. Yayınlanmış satırlar `retention` (7 gün) sonra temizlenir.

### Tüketici: Inbox (idempotent consumer)
1. `processed_events(event_id, consumer)` birincil anahtarı. **"İşlendi" kaydı ve iş etkisi aynı transaction'dadır**:
   iş başarısızsa kayıt da geri alınır (yeniden denenebilir); başarılıysa ikisi birlikte kalıcıdır.
2. Aynı event'i eşzamanlı işleyen iki tüketici varsa ikincisi birincinin commit'ini bekler, sonra tekrar olarak elenir.
3. Sırası bozuk event'ler için read model `last_event_at` ile korunur (eski event yeni durumu ezmez).

### Hata yönetimi
- Geçici hata → container içinde üstel backoff ile yeniden deneme (varsayılan: ilk deneme + 3 retry).
- **Kalıcı hata** (bozuk JSON, eksik zorunlu alan, desteklenmeyen `eventVersion`) → yeniden denenmez, doğrudan `<topic>.DLT`.
- Denemeler tükenirse → `<topic>.DLT` (orijinal key/value/header + hata başlıkları). Offset ilerler; tüketici tıkanmaz (poison message yönetimi).
- Bilinen bir tüketicinin tanımadığı `eventType` → yok sayılır (topic birden çok event türü taşır).
- DLT'deki mesajlar `scripts/dlt.sh` ile incelenir ve kontrollü replay edilir (inbox sayesinde replay güvenlidir) — `docs/runbooks/dead-letter-queue.md`.

### Correlation
`X-Correlation-Id` (Gateway) → MDC → event `correlationId` → tüketicide MDC. Tüketicide üretilen event'lerin `causationId` değeri
tetikleyen event'in `eventId`'sidir. Log deseni: `[servis,correlationId]`.

## Alternatives considered
- **Doğrudan `KafkaTemplate.send` (transaction sonrası):** commit sonrası çökme/broker kesintisinde event kaybolur.
- **Kafka transaction + DB (dual-write, 2PC):** Operasyonel olarak kırılgan; DB ile gerçek atomiklik sağlamaz.
- **CDC / Debezium:** Güçlü bir alternatif; ek altyapı (Kafka Connect) gerektirir ve portföy kapsamını büyütür. Outbox tablosu bu yolu da açık bırakır.
- **Outbox'ta Spring `@TransactionalEventListener(AFTER_COMMIT)` ile publish:** commit ile publish arasında hâlâ kayıp penceresi vardır.
- **Retry'ı sadece uygulama belleğinde tutmak:** süreç yeniden başladığında kaybolur; outbox durumu kalıcıdır.

## Consequences
- (+) Event kaybı yok; duplicate teslimat iş etkisini tekrarlamaz; poison message kuyruğu tıkamaz.
- (+) Broker kesintisinde servis çalışmaya devam eder; event'ler birikir ve broker dönünce sırayla gider.
- (−) Gecikme: poll aralığı (500 ms) kadar ek gecikme.
- (−) Aggregate başına yayın, iterasyon başına bir event ile sınırlıdır (sıra garantisinin bedeli); relay "drain" döngüsüyle bunu telafi eder.
- (−) Kalıcı olarak yayınlanamayan bir satır (ör. aşırı büyük mesaj) kendi aggregate'ini bekletir; operasyonel izleme gerekir
  (outbox backlog metriği Milestone 9'da).
- (−) Her servis `outbox_events` (ve tüketiciler `processed_events`) tablosunu kendi migration'ında taşır.

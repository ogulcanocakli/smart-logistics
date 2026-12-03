# ADR-014: Bildirim teslimat hattı (Kafka → tablo → RabbitMQ → worker)

**Status:** Accepted (Milestone 6). ADR-005'i somutlaştırır.

## Context
Sipariş yaşam döngüsü olayları (Kafka) kullanıcılara bildirim üretmeli. Bildirim gönderimi "bir worker bir kez yapsın, başarısızsa
yeniden denensin, tükenirse DLQ'ya düşsün" semantiği ister (ADR-005). Kafka'dan RabbitMQ'ya geçişte iki sistem arasında dağıtık
transaction yoktur; kayıp ve kopya üretmemeliyiz.

## Decision
```
order.events (Kafka) → [inbox + abonelik eşleşmesi] → notifications tablosu (PENDING)
   → relay (publisher confirm) → notifications.exchange → notifications.email → worker → EmailSender (mock)
                                                         └─(reddedildi)→ notifications.dlx → notifications.email.dlq
```
- **Tablo = RabbitMQ için outbox.** Olay işleme ile bildirim satırı aynı transaction'da (inbox ile birlikte) yazılır; `(eventId, abonelik)`
  için `dedupe_key` UNIQUE olduğundan aynı olay iki kez satır üretmez. Relay `PENDING` satırları `FOR UPDATE SKIP LOCKED` ile alır,
  **yayın onayı (publisher confirm) gelince** `QUEUED` yapar. Yayın başarısızsa tur durur, satırlar `PENDING` kalır.
- **Mesaj yalnızca bildirim id'sini taşır.** Alıcı adresi/içerik broker'a gitmez; worker veritabanından okur (DLQ'da PII birikmez).
- **At-least-once + idempotent worker.** Çökme/cift yayın mesajı ikilemiş olabilir; worker yalnızca `QUEUED` satırı işler
  (`UPDATE … WHERE status = 'QUEUED' RETURNING`), `SENT` olmuş bildirim için ikinci mesaj hiçbir şey yapmaz. Gönderim ile `SENT`
  işaretlemesi arasında çökme tek bir kopya e-postaya yol açabilir; gerçek adaptör `notificationId`'yi sağlayıcı idempotency anahtarı olarak
  kullanmalıdır (port sözleşmesi bunu belirtir).
- **Kayıp mesaj kurtarma:** `QUEUED`'ta `requeue-after` (5 dk) süresinden uzun kalan satırlar `PENDING`'e döndürülür.
- **Retry:** bloklayıcı, üstel backoff (1s, 2s, … tavan 10s, en çok 3 deneme) worker içinde; tükenince satır `FAILED` (`last_error`, `attempts`)
  ve mesaj reddedilir (`requeue=false`) → DLX → `notifications.email.dlq`. Bozuk mesaj doğrudan DLQ'ya. Elle yeniden deneme:
  `POST /api/v1/notifications/{id}/retry` (yalnızca `FAILED`, sayaç sıfırlanır, yeni mesaj üretilir).
- **Kanallar:** `EMAIL` (kuyruk + adaptör) ve `IN_APP` (satır kendisi bildirimdir; doğrudan `SENT`, kuyruğa girmez, kullanıcıya özel gelen kutusu).
- **Abonelikler** (`notification:manage`): `(kanal, hedef, olay türü, opsiyonel mağaza)`. Mağaza boş = tüm mağazalar; olay `storeId`
  taşımıyorsa (eski sürüm) yalnızca "tüm mağazalar" abonelikleri eşleşir. Desteklenen olaylar: `OrderCreated/Failed/Cancelled/Shipped/Delivered`.
- **İçerik:** kodda şablonlar; serbest metin (ör. iptal gerekçesi) kontrol karakterlerinden arındırılır (e-posta başlık enjeksiyonu).
- **Mock adaptör:** e-posta göndermez; son 100 mesajı bellekte tutar, alıcıyı maskeleyerek loglar. `fail.example` alan adı her zaman
  başarısız olur (retry/DLQ'yu denemek için deterministik yol).
- **Event sözleşmesi:** `OrderFailed/Cancelled/Shipped/Delivered`'a opsiyonel `storeId` eklendi (geriye uyumlu; sürüm artmadı).

## Alternatives considered
- **Kafka tüketicisinde doğrudan RabbitMQ'ya yayın:** Kafka offset'i ile yayın arasında atomiklik yok → kayıp/kopya.
- **Doğrudan Kafka tüketicisinde e-posta gönderimi:** retry/DLQ ve rekabetçi tüketim semantiği (ADR-005) kaybolur; yavaş sağlayıcı Kafka tüketimini bloklar.
- **Spring Retry/AMQP `RetryInterceptor`:** Boot 4'te bağımlılık yönetimi değişti; retry mantığı (deneme sayacı, FAILED durumu) iş durumuna bağlı olduğu için uygulama kodunda tutmak hem test edilebilir hem şeffaf.

## Consequences
- (+) Kayıp yok (outbox + onay + kurtarma), kopya zararsız (idempotent worker), tüm durumlar sorgulanabilir.
- (−) Bloklayıcı retry worker thread'ini tutar (prefetch 10); yüksek hacimde gecikmeli yeniden deneme kuyrukları (TTL + DLX) gerekir.
- (−) Gönderim–işaretleme arası çökmede nadir kopya e-posta mümkündür (at-least-once; gerçek adaptörde idempotency anahtarıyla giderilir).
- (−) DLQ'daki mesajlar otomatik tüketilmez; operatör RabbitMQ yönetim arayüzünden inceler/temizler (bkz. runbook). Durumun doğruluk kaynağı veritabanıdır.

# Runbook: Bildirimler (RabbitMQ, retry, DLQ)

Mimari: [ADR-014](../adr/014-notification-delivery-pipeline.md). Durumun **doğruluk kaynağı** `notification_db.notifications` tablosudur
(`PENDING → QUEUED → SENT | FAILED`); RabbitMQ yalnızca taşıyıcıdır.

## Durumu gör
```bash
# API (ADMIN / notification:manage): durum ve olay türüne göre
curl -H "Authorization: Bearer $TOKEN" 'localhost:8080/api/v1/notifications?status=FAILED&size=50'

# RabbitMQ: kuyruk derinlikleri (notifications.email, notifications.email.dlq)
docker compose exec rabbitmq rabbitmqctl list_queues name messages consumers
# Yönetim arayüzü: http://localhost:15672 (.env → RABBITMQ_USER / RABBITMQ_PASSWORD)

docker compose logs notification-service | grep -E "attempt|dead-lettering|Queue publish failed|Re-queued"
```

## Durumlar ve ne yapmalı
| Durum | Anlam | Eylem |
|---|---|---|
| `PENDING` | Oluştu, relay henüz kuyruğa almadı | Normalde saniyeler içinde değişir. Uzun süre `PENDING` ise broker erişilemiyor olabilir (`Queue publish failed` logu); broker dönünce otomatik ilerler |
| `QUEUED` | Broker yayını onayladı, worker bekleniyor | `requeue-after` (5 dk) süresinden uzun kalırsa (mesaj kayboldu / broker temizlendi) otomatik `PENDING`'e döner |
| `SENT` | Gönderildi | — |
| `FAILED` | 3 deneme tükendi (`last_error`, `attempts`), mesaj DLQ'da | Nedeni düzelt, sonra `POST /api/v1/notifications/{id}/retry` |

## Başarısız bildirimi yeniden dene
1. `GET /api/v1/notifications/{id}` → `lastError` nedeni söyler (mock adaptörde `fail.example` alan adı bilerek hep başarısız olur).
2. Kök nedeni gider (alıcı adresi, adaptör/sağlayıcı erişimi).
3. `POST /api/v1/notifications/{id}/retry` → `202`, durum `PENDING`, sayaç sıfırlanır, tam döngü yeniden çalışır. `FAILED` olmayana `409`.

## DLQ (`notifications.email.dlq`)
DLQ'ya düşen mesaj yalnızca bildirim kimliğini taşır (alıcı/içerik yoktur). DLQ otomatik tüketilmez; yeniden deneme API'si **yeni** bir mesaj
üretir, bu yüzden DLQ'daki eski mesaj zararsızdır (worker `QUEUED` olmayan bildirimi işlemez). Şişen DLQ'yu yönetim arayüzünden (Purge) temizleyebilirsin;
bildirimin durumu veritabanında kalır. Bozuk biçimli mesaj (UUID olmayan gövde) retry'sız doğrudan DLQ'ya gider — kaynağını bul (başka bir üretici
bu kuyruğa yazıyor olamaz; yalnızca relay yayınlar).

## Abonelikler
```bash
curl -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' localhost:8080/api/v1/notifications/subscriptions \
  -d '{"channel":"EMAIL","target":"ops@example.com","eventType":"OrderDelivered","storeId":null}'   # storeId boş = tüm mağazalar
```
`channel`: `EMAIL` (hedef: e-posta) veya `IN_APP` (hedef: kullanıcı kimliği, `GET /auth/me` → `id`). Olay türleri: `GET /api/v1/notifications/templates`.
Abonelikten önce gerçekleşmiş olaylar için **geriye dönük bildirim üretilmez**.

## Bilinen sınırlar
- At-least-once: gönderim ile `SENT` işaretlemesi arasında çökme tek bir kopya e-postaya yol açabilir (gerçek adaptör idempotency anahtarı kullanmalı).
- Bloklayıcı retry worker thread'ini tutar; yüksek hacim için gecikmeli yeniden deneme kuyrukları gerekir.
- E-posta adaptörü mock'tur: gerçek e-posta gitmez; son 100 mesaj bellekte tutulur, loglarda alıcı maskelidir.

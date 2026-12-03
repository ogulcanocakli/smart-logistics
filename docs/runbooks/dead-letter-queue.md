# Runbook: Dead-letter queue (DLT)

Tüketici bir mesajı işleyemezse (ADR-006) mesaj `<topic>.DLT`'ye taşınır ve tüketici sonraki mesaja geçer.
DLT'deki her mesaj, orijinal `key`/`value` ile birlikte hata başlıklarını taşır:
`kafka_dlt-original-topic`, `kafka_dlt-original-partition`, `kafka_dlt-original-offset`,
`kafka_dlt-exception-fqcn`, `kafka_dlt-exception-message`, `kafka_dlt-exception-stacktrace`.

## DLT'ye ne düşer?
| Durum | Davranış |
|---|---|
| Bozuk JSON, eksik zorunlu alan, payload şekli uyuşmuyor | Yeniden denenmez, doğrudan DLT |
| Bilinen `eventType`'ın desteklenmeyen `eventVersion`'ı | Yeniden denenmez, doğrudan DLT |
| Handler istisnası (geçici hata) | Üstel backoff ile 3 yeniden deneme (varsayılan), sonra DLT |
| Tanınmayan `eventType` | **DLT'ye gitmez**, yok sayılır |

Handler başarısız olursa "işlendi" kaydı da geri alınır; bu yüzden DLT'deki mesaj **yeniden işlenebilir** durumdadır.

## 1) Durumu gör
```bash
scripts/dlt.sh list                    # hangi DLT'de kaç mesaj var
scripts/dlt.sh inspect product.events  # içerik + hata başlıkları (offset'li)
docker compose logs inventory-service | grep "Dead-lettering"   # ERROR satırı: topic/partition/offset/key
```

## 2) Teşhis et
`kafka_dlt-exception-message` nedeni söyler:
- `not a valid event envelope` / `Payload does not match` → üretici sözleşmeyi bozmuş ya da dışarıdan geçersiz mesaj gelmiş. **Replay anlamsızdır**; üreticiyi düzelt.
- `Unsupported version N` → tüketici henüz bu sürümü desteklemiyor. Tüketiciyi güncelle, **sonra** replay et.
- Başka bir istisna (DB erişimi, NPE…) → kök nedeni düzelt (servis düzeltmesi/altyapı), **sonra** replay et.

## 3) Kontrollü replay
```bash
scripts/dlt.sh replay product.events                    # DLT'deki tüm mesajlar
scripts/dlt.sh replay product.events --from-offset 12   # belirli offset'ten itibaren
```
- Mesajlar aynı `key` ile orijinal topic'e geri yazılır (aggregate sırası korunur).
- Replay **idempotenttir**: daha önce işlenmiş bir `eventId` inbox tarafından elenir; yanlışlıkla iki kez replay etmek zarar vermez.
- Sorun giderilmediyse mesaj yeniden DLT'ye düşer (DLT'ye yeni bir kopya eklenir). Araç, replay'e başlamadan önce DLT'yi **snapshot'lar**; bu yüzden yeniden düşen mesajlar aynı çalıştırmada tekrar replay edilmez (replay döngüsü/fırtınası oluşmaz). 100'den fazla mesaj için `--yes` gerekir.
- Kafka DLT'den mesaj silmez; tekrarlı replay'i önlemek için `--from-offset` kullan.

## 4) Doğrula
```bash
scripts/dlt.sh list
docker compose exec postgres psql -U "$POSTGRES_USER" -d inventory_db \
  -c "select event_type, count(*) from processed_events group by 1"
```

## Outbox birikmesi (üretici tarafı)
Kafka erişilemezse event'ler `outbox_events`'te `published_at IS NULL` olarak birikir ve broker dönünce otomatik gider.
```sql
-- bekleyenler ve en çok denenenler
select count(*) from outbox_events where published_at is null;
select event_type, aggregate_id, attempt_count, last_error
  from outbox_events where published_at is null order by attempt_count desc limit 10;
```
Bir satır çok sayıda denemeye rağmen yayınlanamıyorsa (`last_error`'a bak; örn. mesaj boyutu) kendi aggregate'inin sonraki event'lerini bekletir.

## Takılan siparişler (saga)
Siparişin cevabı hiç gelmezse (servis kapalı, mesaj DLT'de) zaman aşımı devreye girer (ADR-007); elle bir şey yapmak gerekmez:
```sql
-- order_db: süreci süren ve süresi dolmak üzere olan saga'lar
select o.order_number, o.status, s.step, s.status as saga_status, s.deadline_at
  from saga_instances s join orders o on o.id = s.order_id
 where s.status in ('RUNNING', 'COMPENSATING') and s.deadline_at is not null order by s.deadline_at;

-- manuel müdahale gerektirenler (compensation onaylanmadı)
select order_number, failure_reason, updated_at from orders where status = 'FAILED' and failure_reason = 'COMPENSATION_TIMEOUT';
```
`COMPENSATION_TIMEOUT` ile `FAILED` olan sipariş, stok serbest bırakılmamış olabileceği anlamına gelir. Önce Inventory'de
(`select * from stock_reservations where order_id = '<id>'`) durumu doğrula; rezervasyon `ACTIVE` ise
`POST /api/v1/inventory/orders/{orderId}/reservations/release` ile serbest bırak.

## Sevkiyat (saga) takılmaları
- **`SHIPMENT_TIMEOUT` ile `FAILED` olan sipariş:** Shipment Service cevap vermedi; stok serbest bırakıldı (telafi tamamlandı). Shipment servisini
  ve `order.events.DLT`'yi kontrol et. Sevkiyat yine de geç oluştuysa `OrderCancellationRequested` ile iptal edilir; kontrol:
  `select shipment_number, status from shipments where order_id = '<orderId>'` (shipment_db) → `CANCELLED` olmalı.
- **`COMPENSATION_TIMEOUT` (sevkiyat telafisi):** yukarıdaki "Takılan siparişler" adımları geçerlidir; ayrıca sevkiyatın `CANCELLED` olduğunu doğrula.
- **Sevkiyat `READY` ama sipariş `READY_FOR_SHIPMENT` değil** (veya tersi): `OrderReadyForShipment` işlenmedi olabilir →
  `scripts/dlt.sh inspect order.events` ve `docker compose logs shipment-service | grep "Dead-lettering"`.
- **MongoDB kapalıyken:** `POST /shipments/{id}/deliver` ve `POST /shipments/{id}/tracking` hızlıca (~2 sn) `503` döner ve **hiçbir durum değişmez**;
  MongoDB döndüğünde istek aynen yeniden denenir. `GET /shipments/{id}/tracking` `200` + `"degraded": true` ile yalnızca yaşam döngüsünü döndürür.
  Siparişin `OrderShipped`'a kadar olan akışı etkilenmez.

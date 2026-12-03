# ADR-009: PostgreSQL ve MongoDB veri sınırları

**Status:** Accepted

## Context
Shipment Service'in verisi iki farklı karakterde: (1) sevkiyatın kendisi — sipariş bağlantısı, kalemler, durum ve **yetkili durum geçmişi**; Outbox ile
aynı transaction'da güncellenmesi gerekir. (2) Operasyonel takip — yoldaki sevkiyata düşen, **serbest alanlı** noktalar (tarama noktası, sıcaklık,
sürücü notu) ve teslimat belgesi. Blueprint (§14.1), MongoDB'nin gerçek doküman esnekliği ihtiyacına dayanmasını ve aynı verinin gerekçesiz iki
veritabanında çoğaltılmamasını şart koşar.

## Decision

| Veri | Depo | Neden |
|---|---|---|
| `shipments`, `shipment_items`, `shipment_status_history`, outbox/inbox | **PostgreSQL** | Kritik, ilişkisel, transaction + sürüm kontrollü; durum geçişi ve giden event atomik olmalı |
| `shipment_tracking_events` | **MongoDB** | Sevkiyat başına tek doküman, serbest `attributes`; şema esnek |
| `delivery_documents` | **MongoDB** | Belge benzeri, şeması değişken, `_id = shipmentId` |

Kurallar:
1. **Yaşam döngüsü verisi iki yere yazılmaz.** Durum ve geçmiş yalnızca PostgreSQL'dedir (tek doğruluk kaynağı). MongoDB'ye yaşam döngüsü
   kopyası yazılmaz, böylece iki depo arasında uzlaşma sorunu doğmaz.
2. **`GET /shipments/{id}/tracking` birleşik zaman çizelgesidir:** PostgreSQL durum geçmişi (`source: LIFECYCLE`) + MongoDB takip noktaları
   (`source: TRACKING`), zamana göre sıralı; teslim edilmişse teslimat belgesi eklenir.
3. **MongoDB yazmaları PostgreSQL transaction'ının parçası değildir** ve bunu bilerek yönetiriz:
   - Takip noktası: yalnızca MongoDB'ye yazılır (başka yazım yok → çift yazma yok). Sevkiyat `DISPATCHED` olmalı.
   - Teslim: belge **PostgreSQL güncellemesinden önce, aynı iş akışı içinde** yazılır. MongoDB erişilemezse istek başarısız olur (`503`), sevkiyat durumu
     ve event **hiç değişmez**; istemci aynı isteği yeniden dener. Belge yazımı `_id = shipmentId` upsert'idir (idempotent).
   - PostgreSQL commit'i belgeden sonra başarısız olursa MongoDB'de **yetim belge** kalabilir; sevkiyat `DELIVERED` değilse belge hiçbir yerde
     gösterilmez ve yeniden denemede ezilir. Yetkili durum her zaman PostgreSQL'dir.
4. **MongoDB çekirdek değil, tamamlayıcıdır:** readiness yalnızca PostgreSQL'e bağlıdır; MongoDB düşünce Order saga'sı (rezervasyon, sevkiyat planlama,
   sevk) çalışmaya devam eder. Yalnızca MongoDB'ye **yazan** işlemler (takip noktası ekleme, teslim) `503` döner. `GET /tracking` ise **kademeli
   bozulur**: yetkili yaşam döngüsü (PostgreSQL) `degraded: true` işaretiyle döner; tamamlayıcı veri yüzünden tüm görünüm kaybedilmez.
   MongoDB istemcisinin zaman aşımları kısadır (`serverSelectionTimeoutMS=2000`): sürücünün varsayılan 30 sn'lik beklemesi gateway zaman aşımını
   (10 sn) aşar ve istemci `503` yerine `504` görür; kısa süre, hatanın hızlı ve doğru kodla dönmesini sağlar (canlı yığında doğrulandı).
5. **Serbest alanlar sınırlandırılır:** `attributes` yalnızca düz `String` (≤ 500) / `Number` / `Boolean`, en fazla 20 anahtar; anahtarlar
   `^[A-Za-z][A-Za-z0-9_]{0,63}$` (MongoDB operatörü/yol enjeksiyonunu önler: `$set`, `a.b` reddedilir). Doküman başına en fazla 500 takip
   noktası saklanır (`$push ... $slice`); doküman boyutu sınırsız büyümez.
6. Servis başına ayrı MongoDB database ve kullanıcı (`shipment_db` / `shipment_user`, `infrastructure/mongo/init`).

## Alternatives considered
- **Her şey PostgreSQL (`JSONB` sütunu):** Bu ölçekte tek başına yeterlidir ve çift yazma/operasyon maliyetini ortadan kaldırır. MongoDB, çok-teknolojili
  kalıcılığı net sınırlarla göstermek için **bilinçli bir tercihtir**; maliyeti kabul edilemez hale gelirse `attributes` JSONB'ye taşınabilir
  (arayüz `TrackingEventStore`/`DeliveryDocumentStore` portlarının arkasında).
- **Yaşam döngüsünü de MongoDB'ye yazıp sorguları orada yapmak:** İki depo arasında tutarsızlık riski; Outbox ile atomiklik kaybı. Reddedildi.
- **MongoDB multi-document transaction + PostgreSQL için 2PC:** Karmaşık ve kırılgan; gereksiz.
- **Mongo'yu change stream / outbox ile PostgreSQL'den beslemek:** Yaşam döngüsü kopyası gerektirmediğimiz için gereksiz.

## Consequences
- (+) Net sorumluluk ayrımı; yetkili veri transaction'lı, esnek veri esnek.
- (+) MongoDB kesintisi çekirdek akışı durdurmaz.
- (−) Teslim anında MongoDB bağımlılığı vardır (belge yazılamazsa teslim kaydedilemez); bu bilinçli bir "belge yoksa teslim yok" kararıdır.
- (−) Olası yetim belgeler (zararsız, gösterilmez).
- (−) İki veritabanı işletmek ek yük getirir.

# ADR-007: Saga orchestration (sipariş akışı)

**Status:** Accepted

## Context
Sipariş akışı birden çok servisin verisine dokunur (Order, Inventory; Milestone 5'te Shipment). Servisler ayrı veritabanlarına sahip
olduğundan dağıtık ACID transaction yoktur. Gereksinimler: stok bir siparişe iki kez tahsis edilmemeli, başarısız adımlar telafi edilmeli,
siparişin hangi aşamada olduğu izlenebilmeli, takılan süreçler kendiliğinden kurtarılmalı.

## Decision

### Orchestration: Order Service süreci yönetir
- Order Service saga orchestrator'dır; adımları sırayla başlatır, cevapları dinler, durumu `orders` + `saga_instances` tablolarında tutar.
  Inventory yalnızca kendi yerel işini yapar ve sonucunu event olarak bildirir.
- Akış (başarılı): `OrderCreated` → Inventory rezerve eder → `InventoryReserved` → Order `CONFIRMED` (+ `OrderConfirmed`).
- Başarısız: `InventoryReservationFailed` → Order `FAILED` (+ `OrderFailed`). Rezervasyon oluşmadığı için telafi gerekmez.
- Telafi (compensation): iptal veya zaman aşımında `OrderCancellationRequested` → Inventory serbest bırakır → `InventoryReleased` (onay) →
  Order `CANCELLED` (+ `OrderCancelled`).
- Detaylı diyagramlar: [`docs/architecture/order-saga.md`](../architecture/order-saga.md).

### Durum makinesi
`PENDING → RESERVING_STOCK → CONFIRMED → PREPARING → READY_FOR_SHIPMENT → SHIPPED → DELIVERED`, ayrıca `CANCELLATION_PENDING`, `CANCELLED`, `FAILED`.
Geçişler `OrderStatus`'taki açık bir tabloyla kontrol edilir; her geçiş `order_status_history`'ye actor/zaman/önceki-yeni durum/gerekçeyle yazılır.
Blueprint diyagramına tek ekleme: **`RESERVING_STOCK → CANCELLATION_PENDING`** (rezervasyon sonuçlanmadan iptal veya zaman aşımı).
`PENDING` kısa ömürlüdür: sipariş kaydedilirken aynı transaction'da `RESERVING_STOCK`'a geçer.

### Yarışları sıra ve durum çözer
1. **İptal, rezervasyonu "geçemez":** Order'ın tüm event'leri `orderId` key'iyle aynı partition'a yazılır; Inventory `OrderCreated`'ı her zaman
   `OrderCancellationRequested`'dan önce işler. Rezervasyon geç tamamlansa bile serbest bırakılır; stok sızmaz.
2. **Handler'lar durum bazlı ve idempotenttir:** `CANCELLATION_PENDING`'deyken gelen `InventoryReserved`/`InventoryReservationFailed` yok sayılır
   (onay `InventoryReleased` ile beklenir); `FAILED`/`CANCELLED`/`CONFIRMED` siparişe gelen tekrar veya geç event'ler durumu değiştirmez.
   Bilinmeyen siparişe ait event'ler DLT'ye gitmez, günlüğe yazılıp yok sayılır.
3. **Optimistic locking:** sipariş ve saga güncellemeleri sürüm kontrollüdür (`UPDATE ... WHERE version = :v`). API iptali ile eşzamanlı bir saga
   cevabı çakışırsa kaybeden `OptimisticLockingFailureException` alır: API 409 döner (istemci yeniden dener), tüketici ise retry'a girer ve
   yeniden okuduğu yeni durumla doğru kararı verir. "Son yazan kazanır" (lost update) yoktur.
4. **Compensation onayı her zaman gelir:** serbest bırakılacak rezervasyon olmasa bile Inventory boş bir `InventoryReleased` yayınlar
   (`warehouseId: null`, `items: []`); böylece Order iptali deterministik tamamlar.

### İş kuralı başarısızlığı ≠ teknik hata
Stok yetersizliği, kullanılamaz depo/ürün gibi sonuçlar DLT'ye gitmez; `InventoryReservationFailed` event'i olarak saga'ya döner.
Inventory rezervasyonu inbox transaction'ı içinde bir **SAVEPOINT** (`PROPAGATION_NESTED`) ile dener: başarısızlıkta yalnızca rezervasyon geri
alınır, inbox kaydı ve `InventoryReservationFailed` event'i aynı transaction'da kalıcı olur. Yalnızca teknik hatalar istisna olarak yayılır
(retry + DLT, ADR-006).

### Zaman aşımı (takılan saga'lar)
`saga_instances.deadline_at` ile:
- Rezervasyon cevabı `order.saga.reservation-timeout` (varsayılan 2 dk) içinde gelmezse sipariş `CANCELLATION_PENDING`'e alınır
  (gerekçe `RESERVATION_TIMEOUT`, actor `system:saga-timeout`) ve **`OrderCancellationRequested` yayınlanır**: cevap kaybolmuş olabilir veya
  rezervasyon geç tamamlanabilir; ne olursa olsun serbest bırakılır.
- Compensation onayı `order.saga.cancellation-timeout` (varsayılan 5 dk) içinde gelmezse sipariş `FAILED` olur
  (`COMPENSATION_TIMEOUT`, `OrderFailed`) ve **manuel müdahale** gerekir.
- `FULFILLMENT` adımında zaman aşımı yoktur (Milestone 5'te sevkiyat adımları kendi süreleriyle eklenecek).
Zaman aşımı işi her siparişi kendi transaction'ında ve sürüm kontrollü işler; birden çok instance çakışırsa biri atlar.

### Siparişin kendisi
- Yanıt `202 Accepted` + `Location`; sonuç `GET /orders/{id}/status` ile izlenir (durum, saga adımı, tam geçiş geçmişi).
- `Idempotency-Key`: tekrar `200` ve aynı sipariş; aynı anahtar farklı içerikle `409` (istek parmak izi, kalem sırasından bağımsız).
- Mağaza kayıtları Order Service içinde (sınırlı teslimat noktası modeli). Depo seçimi şimdilik istemcidedir (`warehouseId`).

## Milestone 5 uzantısı: sevkiyat adımı

Saga, `CONFIRMED`'tan sonra sevkiyatı da yönetir (sequence: [`order-saga.md`](../architecture/order-saga.md)):

- **Tetikleyici `OrderConfirmed`:** Shipment Service bunu tüketip sevkiyatı planlar. Blueprint'teki komut adlı `ShipmentRequested` kullanılmadı
  (aynı kural: `InventoryReservationRequested` gibi komutlar event olmaz). Bu yüzden `OrderConfirmed` teslimat noktasını ve kalemleri taşır
  (v1'e **geriye uyumlu eklenen** opsiyonel alanlar; sürüm politikası gereği yeni sürüm gerekmedi).
- **Yeni saga adımı `SHIPMENT_CREATION`** (kendi `shipment-timeout`'u, varsayılan 2 dk): `ShipmentCreated` → `FULFILLMENT`; hazırlık (`prepare`)
  ancak sevkiyat planlandıktan sonra başlar (`409` aksi halde).
- **Telafi:** `ShipmentCreationFailed` (iş kuralı, ör. kapasite) veya `SHIPMENT_TIMEOUT` → `OrderCancellationRequested` (stok serbest bırakılır,
  var olan sevkiyat iptal edilir) → onay gelince sipariş **`FAILED`** olur (`SHIPMENT_CREATION_FAILED` / `SHIPMENT_TIMEOUT`). Kullanıcı iptalinden
  farkı: sonuç `CANCELLED` değil `FAILED`'dır (`Order.isFailureCompensation()`); telafi sırasında gelen kullanıcı iptali etkisizdir.
- **Hazırlık ve sevk:** `READY_FOR_SHIPMENT` → `OrderReadyForShipment` → Shipment sevkiyatı `READY` yapar. **Sevk yalnızca `READY` sevkiyata** yapılabilir.
  Sipariş `READY_FOR_SHIPMENT`'tan sonra iptal edilemediği için "iptal ile sevk yarışı" yapısal olarak yoktur.
- **Teslimat zinciri:** `ShipmentDispatched` → Order `SHIPPED` (+ `OrderShipped`); `ShipmentDelivered` → `DELIVERED`, saga `COMPLETED` (+ `OrderDelivered`).
- **Aşağı akış temizliği:** Shipment, `OrderCancellationRequested`'ı da tüketir ve henüz sevk edilmemiş sevkiyatı iptal eder
  (sıra garantisi: `OrderConfirmed` her zaman iptalden önce işlenir; geç oluşan sevkiyat da iptal edilir). Order bunu beklemez; iptal tamamlanması
  yalnızca Inventory onayına bağlıdır.
- Sevk edilmiş sevkiyat iptal edilmez; böyle bir istek gelirse (olmamalı) günlüğe `ERROR` yazılır ve veri değiştirilmez.

## Alternatives considered
- **Choreography (merkezi yönetici yok):** Servisler birbirinin event'ine tepki verir. Küçük akışlarda basit, ama iptal/zaman aşımı/telafi
  mantığı servislere dağılır, "sipariş şu an nerede?" sorusu cevapsızlaşır. Sipariş süreci için görünürlük öncelikli.
- **Saga framework (Temporal, Camunda, Axon):** Güçlü, ancak büyük bağımlılık ve operasyonel yük; projenin amacı desenin kendisini göstermek.
- **2PC / XA:** Servisler arası veritabanı sahipliği ve mesaj altyapısıyla uyumsuz, kırılgan.
- **Senkron REST ile rezervasyon:** Order, Inventory kesintisinden doğrudan etkilenir; zincirleme hata ve zaman aşımı yönetimi gerekir.

## Consequences
- (+) Süreç durumu tek yerde, sorgulanabilir; başarısız/iptal akışları deterministik ve test edilmiştir.
- (+) Telafi kaybolan mesajlara ve geç cevaplara karşı dayanıklıdır.
- (−) Nihai tutarlılık: sipariş `RESERVING_STOCK`'ta bir süre kalır; istemci durumu yoklamalıdır.
- (−) `OrderCancellationRequested`/`InventoryReleased` çifti protokolün parçasıdır; yeni tüketiciler bu sözleşmeye uymalıdır.
- (−) Sevkiyat sonrası iptal desteklenmez (ayrı iade süreci gerekir; kapsam dışı). Teslimat başarısızlığı/iade akışı da yoktur.
- (−) Depo eşleştirme (stok bulamazsa başka depoyu deneme) henüz yok; `InventoryReservationFailed` sonrası yeniden deneme adımı olarak eklenebilir.

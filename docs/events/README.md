# Event kataloğu ve sözleşme kuralları

Kod: `backend/shared/event-contracts` (framework'süz record'lar). Güvenilirlik mekanizması: [ADR-006](../adr/006-transactional-outbox-and-inbox.md).

## Envelope (tüm event'ler)

```json
{
  "eventId": "a3e3f4f0-5c3a-4c8d-8d2a-111111111111",
  "eventType": "ProductCreated",
  "eventVersion": 1,
  "aggregateType": "Product",
  "aggregateId": "6264cff2-ee01-4803-a93f-6d0cbc177778",
  "occurredAt": "2026-12-03T12:00:00Z",
  "correlationId": "demo-001",
  "causationId": null,
  "producer": "product-service",
  "payload": { }
}
```

| Alan | Anlam |
|---|---|
| `eventId` | Benzersiz; tüketicinin idempotency anahtarı |
| `eventType` | Geçmiş zamanlı olay adı (`ProductCreated`). Komut adı kullanılmaz |
| `eventVersion` | Payload sözleşmesinin sürümü |
| `aggregateType` / `aggregateId` | Olayın sahibi; **`aggregateId` Kafka partition key'idir** (aggregate bazında sıra korunur) |
| `occurredAt` | UTC, ISO-8601 |
| `correlationId` | İstek/iş akışı boyunca sabit (HTTP `X-Correlation-Id` ile aynı) |
| `causationId` | Bu event'i tetikleyen event'in `eventId`'si (HTTP kökenli event'lerde `null`) |
| `producer` | Üreten servis (`spring.application.name`) |

> Not: Outbox `payload` sütunu PostgreSQL `JSONB` olduğundan Kafka'ya giden JSON'un anahtar sırası ve boşlukları normalize edilmiş olabilir
> (`"eventId": "..."`). Anlam değişmez; tüketiciler JSON'u ayrıştırmalı, metin eşleştirmesi yapmamalıdır.

Kafka header'ları (ek kolaylık, kaynağı envelope'tur): `eventId`, `eventType`, `eventVersion`, `correlationId`.

## Sürümleme politikası

| Değişiklik | Sürüm | Kural |
|---|---|---|
| Opsiyonel alan **ekleme** | Aynı sürüm | Tüketiciler bilinmeyen alanları yok sayar (*tolerant reader*); eksik opsiyonel alan `null` okunur |
| Alan silme/yeniden adlandırma/anlam veya tip değişikliği, zorunlu alan ekleme | **Yeni sürüm** (`eventVersion: 2`) | Geçiş süresince üretici her iki sürümü yayınlar; tüm tüketiciler v2'ye geçince v1 kaldırılır |
| Yeni `eventType` | — | Mevcut tüketiciler tanımadığı türü yok sayar |
| Enum değeri ekleme | Aynı sürüm | Payload'larda enum'lar `String`'dir; tüketici bilinmeyen değere dayanıklı olmalıdır |

Tüketici davranışı:
- Tanımadığı **`eventType`** → yok sayılır, DLT'ye gitmez.
- Bildiği türün desteklemediği **`eventVersion`** → yeniden denenmez, **DLT**'ye gider (sessizce yanlış işlemek yerine görünür kılınır).
- Bozuk JSON / eksik zorunlu envelope alanı → DLT.

Hassas veri (parola, token, kişisel veri) payload'a konmaz; payload yalnızca tüketicinin ihtiyaç duyduğu veriyi taşır.

## Topic'ler (Compose'ta `kafka-init` ile oluşturulur; 3 partition, RF 1; her biri için 1 partition'lı `<topic>.DLT`)

| Topic | Producer | Consumer (bugün) | Consumer (planlanan) |
|---|---|---|---|
| `product.events` | Product | Inventory (referans modeli), Search (indeks) | — |
| `warehouse.events` | Warehouse | Inventory (referans modeli), Reporting (depo adları) | — |
| `inventory.events` | Inventory | Order (saga), Reporting (stok delta'ları) | — |
| `order.events` | Order | Inventory (saga), Shipment (saga), Notification (`OrderCreated/Failed/Cancelled/Shipped/Delivered`), Search (indeks), Reporting (olgu tablosu) | — |
| `shipment.events` | Shipment | Order (saga), Search (indeks), Reporting (olgu tablosu) | — |

## Event'ler (hepsi `eventVersion: 1`)

### `product.events` — aggregate: `Product` (key = `productId`)
| Event | Ne zaman | Payload |
|---|---|---|
| `ProductCreated` | Ürün oluşturuldu | `productId, sku, barcode, name, categoryId, unit, active` |
| `ProductUpdated` | Ürün güncellendi (**tam görüntü**, delta değil) | `productId, sku, barcode, name, categoryId, unit, active` |
| `ProductDeactivated` | Ürün aktiften pasife geçti (`DELETE` veya `PUT active=false`); zaten pasifse üretilmez | `productId, sku` |

### `warehouse.events` — aggregate: `Warehouse` (key = `warehouseId`)
| Event | Ne zaman | Payload |
|---|---|---|
| `WarehouseCreated` | Depo oluşturuldu | `warehouseId, code, name, city, country, status` |
| `WarehouseUpdated` | Depo güncellendi (tam görüntü) | `warehouseId, code, name, city, country, status` |

> `WarehouseUpdated` blueprint'teki event listesinde yoktu; depo durumu (örn. `MAINTENANCE`) değişimini tüketicilere iletmek için eklendi.

### `inventory.events`
| Event | Aggregate / key | Ne zaman | Payload |
|---|---|---|---|
| `StockAdjusted` | `StockItem` / `warehouseId:productId` | Giriş/çıkış/düzeltme | `movementId, warehouseId, productId, movementType, quantity, onHandDelta, onHandQuantity, reservedQuantity, referenceId` |
| `InventoryReserved` | `StockReservation` / `orderId` | Sipariş için stok rezerve edildi (idempotent tekrar event üretmez) | `orderId, warehouseId, items[{productId, quantity}]` |
| `InventoryReleased` | `StockReservation` / `orderId` | Rezervasyon serbest bırakıldı (yalnızca gerçekten bırakılanlar) | `orderId, warehouseId, items[{productId, quantity}]` |

| `InventoryReservationFailed` | `StockReservation` / `orderId` | Rezervasyon **iş kuralı** nedeniyle yapılamadı (teknik hata değil; saga sonucu) | `orderId, warehouseId, reason, productId, requested, available` |

`reason`: `INSUFFICIENT_STOCK` (productId/requested/available dolu), `WAREHOUSE_NOT_OPERATIONAL`, `PRODUCT_INACTIVE`, `INVALID_ORDER`.
Tüketici bilinmeyen `reason` değerine dayanıklı olmalıdır.

`InventoryReleased` özel durumu: serbest bırakılacak rezervasyon yoksa (hiç oluşmamış ya da zaten serbest bırakılmış) **saga onayı olarak**
`warehouseId: null`, `items: []` ile yayınlanır; yalnızca `OrderCancellationRequested`'a cevap olarak üretilir.

### `order.events` — aggregate: `Order` (key = `orderId`)
| Event | Ne zaman | Payload |
|---|---|---|
| `OrderCreated` | Sipariş kaydedildi, saga başladı; Inventory rezerve eder | `orderId, orderNumber, storeId, warehouseId, items[{productId, quantity, unit}]` |
| `OrderConfirmed` | Stok rezerve edildi (`CONFIRMED`). **Shipment bunu tüketip sevkiyatı planlar** | `orderId, orderNumber, warehouseId, storeId, storeCode, storeName, storeCity, items[{productId, quantity, unit}]` |
| `OrderFailed` | `RESERVING_STOCK → FAILED` (`INSUFFICIENT_STOCK`, …) veya `CANCELLATION_PENDING → FAILED` (`SHIPMENT_CREATION_FAILED` / `SHIPMENT_TIMEOUT` telafisi tamamlandı, ya da `COMPENSATION_TIMEOUT`) | `orderId, orderNumber, reason, detail, storeId`¹ |
| `OrderCancellationRequested` | İptal başladı: Inventory rezervasyonları serbest bırakmalı ve `InventoryReleased` ile onaylamalı | `orderId, warehouseId, reason, requestedBy` (`api` veya `system:saga-timeout`) |
| `OrderCancelled` | Compensation onaylandı, iptal tamamlandı | `orderId, orderNumber, reason, storeId`¹ |
| `OrderReadyForShipment` | Depo operatörü hazırladı (`READY_FOR_SHIPMENT`); Shipment sevkiyatı `READY` yapar | `orderId, orderNumber, shipmentId` |
| `OrderShipped` | `SHIPPED` (Shipment'in `ShipmentDispatched`'ından türer) | `orderId, orderNumber, shipmentId, storeId`¹ |
| `OrderDelivered` | `DELIVERED` (Shipment'in `ShipmentDelivered`'ından türer) | `orderId, orderNumber, shipmentId, storeId`¹ |

¹ `storeId`, Milestone 6'da `OrderFailed/Cancelled/Shipped/Delivered`'a **opsiyonel alan olarak eklendi** (sürüm artmadı): Notification mağaza bazlı abonelikleri bununla eşler. Eski mesajlarda `null` gelir; bu durumda yalnızca "tüm mağazalar" abonelikleri eşleşir.

`OrderCancellationRequested.reason` değerleri: kullanıcı gerekçesi (serbest metin), `RESERVATION_TIMEOUT`, `SHIPMENT_CREATION_FAILED`, `SHIPMENT_TIMEOUT`.
Hata kaynaklı telafiler (`SHIPMENT_*`) sonunda `OrderFailed` ile biter; kullanıcı iptali ve `RESERVATION_TIMEOUT` `OrderCancelled` ile.

**Sürüm politikası örneği:** `OrderConfirmed` v1'e `storeId, storeCode, storeName, storeCity, items` alanları sonradan eklendi. Bunlar
opsiyonel/ek alanlar olduğu için sürüm artmadı; eski bir yayıncıdan gelen eksik alanlı mesaj Shipment'ta `ShipmentCreationFailed(INVALID_REQUEST)`
olarak sonuçlanır (DLT'ye gitmez).

### `shipment.events` — aggregate: `Shipment` (key = `shipmentId`; `ShipmentCreationFailed` için `orderId`)
| Event | Ne zaman | Payload |
|---|---|---|
| `ShipmentCreated` | `OrderConfirmed` için sevkiyat planlandı (siparişe tekrar `OrderConfirmed` gelirse mevcut sevkiyat için yeniden duyurulur) | `shipmentId, shipmentNumber, orderId, warehouseId, orderNumber`², `storeId`² |
| `ShipmentCreationFailed` | Sevkiyat iş kuralı nedeniyle planlanamadı (teknik hata değil; saga sonucu) | `orderId, reason, detail` — `reason`: `CAPACITY_EXCEEDED`, `INVALID_REQUEST` |
| `ShipmentDispatched` | `READY → DISPATCHED` (tekrar çağrı event üretmez) | `shipmentId, orderId, carrier, vehiclePlate, packageCount, dispatchedAt` |
| `ShipmentDelivered` | `DISPATCHED → DELIVERED` | `shipmentId, orderId, receivedBy, deliveredAt` |
| `ShipmentCancelled` | Sevk edilmemiş sevkiyat, sipariş iptali/telafisi nedeniyle iptal edildi | `shipmentId, orderId, reason` |

² `orderNumber` ve `storeId`, Milestone 7'de `ShipmentCreated`'a **opsiyonel alan olarak eklendi** (sürüm artmadı): Search ve Reporting bunlarla sevkiyatı siparişe/mağazaya bağlar. Eski mesajlarda `null` gelir.

> **Saklama:** Search ve Reporting bu topic'leri baştan oynatarak yeniden kurulabildiğinden olaylar süresiz saklanır (`retention.ms=-1`, compose `kafka-init`; ADR-015/016).

> `ShipmentRequested` (blueprint) kullanılmadı: komut adı yasağı (§10.3); sevkiyat talebi `OrderConfirmed`'ın kendisidir. `ShipmentCancelled` ve
> `OrderReadyForShipment/Shipped/Delivered` blueprint listesinde yoktu; yaşam döngüsünü aşağı akış servislerine (Search, Reporting, Notification) duyurmak için eklendi.

> Blueprint'teki `InventoryReservationRequested` kullanılmadı: komut adlı event'ler yasaktır (§10.3); rezervasyon talebi `OrderCreated`'ın kendisidir.
> `OrderCancellationRequested` (başladı) ile `OrderCancelled` (bitti) ayrıdır: Inventory'nin tepki vereceği an ile aşağı akış servislerinin
> (Search, Reporting, Notification) göreceği nihai gerçek farklıdır.

## Yeni event eklerken
1. Payload record'ını `event-contracts` içine ekle, `EventTypes`/`Topics` sabitlerini güncelle.
2. Üretici serviste `application/port` altında portu genişlet; `infrastructure/messaging` adaptörü `OutboxEventPublisher.publish(...)` çağırsın
   (**iş transaction'ının içinde**).
3. Tüketicide `EventHandlers.create().on(type, version, PayloadClass.class, handler)` ile kaydet.
4. Bu kataloğu güncelle; breaking change ise sürüm politikasını uygula.

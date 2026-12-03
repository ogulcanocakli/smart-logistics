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
| `product.events` | Product | Inventory (referans modeli) | Search, Reporting |
| `warehouse.events` | Warehouse | Inventory (referans modeli) | Reporting |
| `inventory.events` | Inventory | — | Order (saga, M4), Search, Reporting |
| `order.events` | — (M4) | — | Inventory, Search, Reporting |
| `shipment.events` | — (M5) | — | Order, Search, Reporting |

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

`InventoryReservationFailed` Milestone 4'te (saga) eklenecek: başarısız rezervasyon transaction'ı geri alındığı için bu event ayrı bir transaction'da üretilmelidir.

## Yeni event eklerken
1. Payload record'ını `event-contracts` içine ekle, `EventTypes`/`Topics` sabitlerini güncelle.
2. Üretici serviste `application/port` altında portu genişlet; `infrastructure/messaging` adaptörü `OutboxEventPublisher.publish(...)` çağırsın
   (**iş transaction'ının içinde**).
3. Tüketicide `EventHandlers.create().on(type, version, PayloadClass.class, handler)` ile kaydet.
4. Bu kataloğu güncelle; breaking change ise sürüm politikasını uygula.

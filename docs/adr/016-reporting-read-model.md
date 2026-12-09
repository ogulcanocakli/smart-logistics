# ADR-016: Raporlama, olaylardan beslenen PostgreSQL read model'idir

**Status:** Accepted (Milestone 7)

## Context
Dashboard ve raporlar (sipariş sayısı/durum dağılımı, depo bazlı stok, sevkiyat performansı, günlük operasyon metrikleri) operasyonel
transaction'ları yavaşlatmamalı ve başka servislerin veritabanlarına dokunmamalıdır.

## Decision
**`reporting-service` (8089, `reporting_db`)** `order.events`, `shipment.events`, `inventory.events` ve `warehouse.events`'i tüketir ve sorgu için
düzenlenmiş **olgu tablolarına** yazar: `order_facts`, `shipment_facts`, `stock_levels`, `warehouse_refs` (+ `projection_checkpoint`). Raporlar bu tablolardan SQL ile
hesaplanır; günlük metrikler ayrı sayaç tablosu değil olgu zaman damgalarından türetilir (tek doğruluk kaynağı, yeniden oluşturmada otomatik doğru).

**Sıraya duyarsız, tekrara dayanıklı güncellemeler:** durum yalnızca daha yüksek dereceye ilerler (Search ile aynı dereceler), zaman damgaları ilk değeri korur
(`COALESCE`), eksik alan mevcut değeri silmez, depo görüntüsünde en yeni olay kazanır. **Stok DELTA olarak toplanır** (`on_hand += onHandDelta`; `InventoryReserved/Released` ile
`reserved ±= miktar`): toplama sırayı önemsemez, ancak tekrar edilirse çift sayılır — bu yüzden tüketici **inbox** (`processed_events`) kullanır ve her olay bir kez işlenir.
`reserved` olaylar tamamlanana dek geçici olarak negatif görünebilir (iade, rezervasyondan önce işlenirse) ve yakınsar.

**Tazelik görünür:** dashboard `dataAsOf` (uygulanan en yeni olayın zamanı) ve `rebuilding` bayrağını döner; veri nihayetinde tutarlıdır.

**API (`report:read`):** `GET /api/v1/reports/dashboard`, `/orders/status`, `/orders/daily?from&to` (UTC günleri, boş günler sıfır, varsayılan 30 gün, en çok 366), `/stock/warehouses`,
`/shipments/performance?from&to` (teslim oranı, ortalama hazırlık ve taşıma süresi saat, taşıyıcı dağılımı). `report:read` yalnızca ADMIN, LOGISTICS_MANAGER ve REPORT_VIEWER'dadır:
toplu veriler mağaza bazında sınırlandırılmadığı için mağaza/depo operatörlerinde yoktur (403).

**Yeniden oluşturma** (`POST /api/v1/reports/admin/rebuild`, `report:admin`, 202): canlı tüketiciler duraklatılır → read model ve bu projection'ın inbox kayıtları tek transaction'da temizlenir → dört topic
baştan o anki sona **aynı dispatcher/inbox ile** oynatılır → tüketiciler sürer (kendi offset'lerinden yeniden işledikleri olaylar inbox'ta elenir; stok çift sayılmaz — testle kanıtlı).

## Alternatives considered
- **Operasyonel servislerin veritabanlarını doğrudan sorgulamak:** database-per-service ilkesini ve izolasyonu bozar, operasyonel yükü artırır.
- **Sayaç tabloları (`daily_metrics`) olay başına artırmak:** hızlıdır ama yeniden oluşturma/çift sayım riski taşır; olgulardan türetmek daha basit ve doğrudur.
- **Search (Elasticsearch) üzerinden raporlama:** agregasyonlar mümkündür ama nihai tutarlı indeksin üzerine kesin sayılar kurmak yanlış güven verir; ilişkisel read model uygun.

## Consequences
- (+) Raporlar operasyonel servisleri etkilemez; olay kaybında/bozulmada yeniden oluşturma ile iyileşir.
- (−) Yeniden oluşturma **yerinde**dir (golge tablo yok): süresince dashboard kısmi/boş görünür (`rebuilding: true`), hata olursa read model kısmi kalır ve işlem tekrar çalıştırılmalıdır.
- (−) Stok yalnızca olaylardan türer: Inventory'nin olay üretmediği değişiklikler (örn. ileride eklenecek `CONSUMED`) yansımaz; ürün bazında stok ve ürün adı raporda yoktur (yalnızca depo bazlı özet).
- (−) `PREPARING` için olay olmadığından hazırlık süresi `confirmed → ready` aralığı olarak ölçülür; zaman dilimi UTC'dir.
- (−) Olaylar Kafka'da sınırsız saklanır (ADR-015 ile aynı sınırlama).

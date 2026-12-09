# ADR-015: Arama indeksi bir projection'dır (Kafka → Elasticsearch) ve yeniden oluşturulabilir

**Status:** Accepted (Milestone 7)

## Context
Ürün adı/SKU/barkod, sipariş numarası/durumu ve sevkiyat filtreleri için tam metin arama gerekir. Elasticsearch ana veri kaynağı olamaz
(nihai tutarlıdır, kritik kararlar için kullanılmaz); silinip yeniden kurulabilmelidir (blueprint test #10). Arama servisi başka servislerin
veritabanlarına ve iç sınıflarına erişemez (database-per-service).

## Decision
**`search-service` (8088) yalnızca Kafka olaylarından beslenir** (`product.events`, `order.events`, `shipment.events`); kendi PostgreSQL'i yoktur,
başka servisi senkron çağırmaz. İndeksler `products`, `orders`, `shipments` **alias**'larıdır; fiziksel indeks adı mapping sürümünü taşır
(`products-v1-<zaman>`). Mapping `dynamic: strict`'tir (beklenmeyen alan sessizce şema üretmez, yazma hata verir); `sl_text` analizörü
(standard + lowercase + asciifolding) ve `sl_keyword` normalizer'ı Türkçe karakter/harf duyarsız aramayı sağlar.

**Projection sıraya duyarsız ve tekrara dayanıklıdır** (inbox gerekmez): her olay bir *scripted upsert*'tir.
- Ürün: tam görüntü, **en yeni olay kazanır** (olayın mikrosaniye zamanı dokümandaki `eventAt` ile karşılaştırılır; eski olay etkisizdir; silinen alan açıkça `null` yazılır).
- Sipariş/sevkiyat: alanlar değişmez olgulardır; **durum yalnızca daha yüksek dereceye ilerler** (sipariş: RESERVING_STOCK 1 … DELIVERED 6, CANCELLED 8, FAILED 9;
  sevkiyat: CREATED 1 … CANCELLED 5). Teslim olayı oluşturma olayından önce gelse bile doküman doğru sonuca yakınsar (testle kanıtlı).
- `OrderReadyForShipment` hem siparişi hem sevkiyatı (`READY`) günceller. `ShipmentCreated`'a opsiyonel `orderNumber`/`storeId` eklendi (v1, geriye uyumlu).

**Yeniden oluşturma** (`POST /api/v1/search/admin/rebuild`, `search:admin`, arka planda, 202):
1. Yeni fiziksel indeksler kurulur; alias'lar eski indekslerde kalır, **arama kesintisiz** sürer.
2. Grupsuz bir tüketici her topic'i baştan o anki sona oynatır (aynı eşleme kodu); canlı tüketiciler bu sırada eski indekse yazmaya devam eder.
3. Canlı tüketiciler **duraklatılır**, arada gelen olaylar da oynatılır (yetişme), yeni indeksler yenilenir.
4. Alias'lar **atomik** olarak yeni indekslere taşınır, eski indeksler silinir; canlı tüketiciler sürer (kendi offset'lerinden yeniden işledikleri olaylar zararsızdır, projection idempotent).
Hata olursa yeni indeksler silinir, eskiler dokunulmaz kalır. Okunamayan tek bir mesaj yeniden oluşturmayı durdurmaz (atlanır ve sayılır; canlı tüketici onu DLT'ye gönderir).
Gereksinim: olaylar Kafka'da saklanır (compose'ta `retention.ms=-1`).

**Güvenlik:** Elasticsearch kimlik doğrulamalı (`ELASTIC_PASSWORD`); servis `elastic` süper kullanıcısını değil, yalnızca `products*/orders*/shipments*`
üzerinde yetkili kısıtlı `search_user`'ı kullanır (`elasticsearch-init`). `action.auto_create_index=false`. Arama `search:read` ister; **mağaza operatörü
yalnızca kendi mağazasının sipariş/sevkiyatını bulur** (filtre sunucuda zorlanır, başka mağaza 403, mağazası bilinmeyen kayıtlar görünmez). Kullanıcı metni hiçbir
zaman sorgu sözdizimi olarak yorumlanmaz (`query_string` yok; `match/term/prefix` parametreleri). Yeniden oluşturma yalnızca `search:admin` (ADMIN).

## Alternatives considered
- **Kaynak servislerin REST API'lerinden toplu export ile yeniden oluşturma:** servisler arası bağımlılık ve yük; olay tabanlı projection ile çelişir.
- **Spring Data Elasticsearch / resmi Java istemcisi:** alias takası, bulk scripted upsert ve ham sorgu üzerinde tam denetim gerekiyor; ince bir `RestClient` sarmalayıcısı yeterli ve şeffaf.
- **Zaman damgası yerine ES external versioning:** kısmi (çok olaylı) doküman güncellemelerinde update API ile birlikte kullanılamaz.

## Consequences
- (+) Kayıp, bozuk ya da silinmiş indeks bir komutla geri gelir; arama yeniden oluşturma sırasında kesintisizdir.
- (+) Projection kuralları gerçek Elasticsearch'e karşı test edilir (sıra, tekrar, strict mapping, UTF-8, mağaza kapsamı, rebuild + canlı trafik).
- (−) Kafka'da **sınırsız saklama** (yerel geliştirme). Üretimde sıkıştırılmış snapshot topic'i veya kaynak servislerden export gerekir; aksi halde disk büyür.
- (−) `PREPARING` durumu için olay yoktur; indekste `CONFIRMED` → `READY_FOR_SHIPMENT` arası görünmez.
- (−) Nihai tutarlılık: olay → indeks gecikmesi saniyeler; `track_total_hits` ve 10 000'lik sonuç penceresi sınırı vardır (derin sayfalama yok).
- (−) Yeniden oluşturma durumu bellektedir ve tek örnek varsayar; çok örnekli çalıştırmada dağıtık kilit gerekir.
- (−) DLT'ye düşen (ör. Elasticsearch uzun süre kapalıyken) olaylar otomatik oynatılmaz: indeksi tam yeniden oluşturmak bu boşluğu da kapatır.

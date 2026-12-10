# Runbook: Arama ve raporlama (Elasticsearch, read model, yeniden oluşturma)

Tasarım: [ADR-015](../adr/015-search-projection-and-rebuild.md) (arama), [ADR-016](../adr/016-reporting-read-model.md) (raporlama).
Her ikisi de **türetilmiş veridir**: kaynak doğruluk servislerin kendi veritabanlarındadır; bozulursa/silinirse Kafka olaylarından yeniden kurulur.

## Durumu gör
```bash
# Arama: alias -> fiziksel indeks ve doküman sayıları (ADMIN)
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/search/admin/indices
# Elasticsearch doğrudan (yönetici parolası .env -> ELASTIC_PASSWORD)
curl -u "elastic:$ELASTIC_PASSWORD" 'localhost:9200/_cat/indices?v'
curl -u "elastic:$ELASTIC_PASSWORD" 'localhost:9200/_cat/aliases/products,orders,shipments?v'

# Raporlama: verinin tazeliği (dataAsOf = uygulanan en yeni olay) ve rebuilding bayrağı
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/reports/dashboard

# Tüketici gecikmesi (Kafka)
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 \
  --describe --group search-service
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 \
  --describe --group reporting-service
```
Elasticsearch erişilemezse arama uçları `503` döner ama servis **hazır** kalır (yönetim portunda `/actuator/health` DOWN, `readiness` UP; bkz. [observability.md](observability.md)); raporlar etkilenmez.

## Arama indeksini yeniden oluştur (kesintisiz)
Ne zaman: indeks silindi/bozuldu, mapping/analizör değişti (sürümü `IndexEntity.MAPPING_VERSION` ile artır), Elasticsearch uzun süre kapalıyken olaylar DLT'ye düştü, projection kuralı düzeltildi.
```bash
curl -X POST -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/search/admin/rebuild   # 202
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/search/admin/rebuild            # state, processed, skipped, indices, error
```
- Arama süresince eski indekste **kesintisiz** çalışır; bitince alias'lar atomik taşınır, eski indeksler silinir.
- `state: FAILED` ise `error` nedeni söyler; **eski indeksler dokunulmadan kalır**, yeni olanlar temizlenir. Nedeni gider ve tekrar çalıştır.
- `skipped > 0`: okunamayan/desteklenmeyen sürümlü mesajlar atlandı (aynıları canlı tüketicide DLT'ye de düşer; bkz. [dead-letter-queue.md](dead-letter-queue.md)).
- Aynı anda tek rebuild çalışır (ikincisi `409`). Tek servis örneği varsayılır.
- Olaylar Kafka'da **saklanmalıdır** (`retention.ms=-1`, compose `kafka-init`). Retention kısaltıldıysa eski olaylar yeniden oluşturmada eksik kalır.

Elle felaket testi (blueprint #10):
```bash
for i in products orders shipments; do   # tüm fiziksel indeksleri sil (alias'lar da gider)
  for idx in $(curl -s -u "elastic:$ELASTIC_PASSWORD" "localhost:9200/_alias/$i" | tr ',' '\n' | sed -n 's/^{\?"\([^"]*\)":{.*/\1/p'); do
    curl -s -u "elastic:$ELASTIC_PASSWORD" -X DELETE "localhost:9200/$idx"; done; done
# servis alias'ları boş olarak kendi kurar (<=30 sn); sonra rebuild:
curl -X POST -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/search/admin/rebuild
```

## Raporlama read model'ini yeniden oluştur (yerinde)
```bash
curl -X POST -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/reports/admin/rebuild   # 202
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/reports/admin/rebuild            # durum
```
- Tablolar **yerinde** kurulur: süresince dashboard kısmi/boş görünür ve `rebuilding: true` döner. Trafiğin az olduğu bir zamanda çalıştır.
- Hata olursa (`FAILED`) read model **kısmi kalır**: nedeni gider ve yeniden çalıştır (idempotent: önce her şey temizlenir).
- Stok DELTA ile toplandığı için **kesinlikle** yarım bırakılıp canlı tüketiciyle karıştırılmamalıdır; rebuild canlı tüketicileri duraklatır ve inbox'ı da temizler (bu servis içinde sağlanır; Kafka offset'ini elle sıfırlama).

## Sık sorunlar
| Belirti | Neden / çözüm |
|---|---|
| İlk kurulumda/yeni tüketici grubunda arama dakikalarca eksik | Yeni grup Kafka geçmişini baştan okur; geçmişte zehirli (okunamayan) mesaj varsa her biri tek tek DLT'ye gönderilir (~0,5 sn). `kafka-consumer-groups ... --group search-service` gecikmenin azaldığını gösterir; hızlı çözüm için `scripts/dlt.sh` ile DLT'yi inceleyin |
| Arama sonucu yeni kayıt yok | Olay → indeks gecikmesi (saniyeler) veya tüketici gecikmesi: `kafka-consumer-groups ... --group search-service`. DLT'de mesaj var mı: `scripts/dlt.sh list` |
| Arama `503` | Elasticsearch erişilemiyor/yetki: `docker compose ps elasticsearch`, `ELASTICSEARCH_PASSWORD` = `.env` `SEARCH_ES_PASSWORD` mi, `elasticsearch-init` tamamlandı mı |
| Servis `index_not_found` loglıyor | Alias henüz yok (Elasticsearch geç geldi): 30 sn içinde kendini onarır; ya da `rebuild` |
| `mapper_parsing_exception` / `strict_dynamic_mapping_exception` | Olaya yeni alan eklendi ama mapping güncellenmedi: `IndexDefinitions` + projection kuralını güncelle, sürümü artırıp `rebuild` |
| Dashboard `dataAsOf` çok eski | `reporting-service` tüketici gecikmesi veya durmuş: `docker compose logs reporting-service`, `--group reporting-service` |
| Rapor stoğu negatif `reserved` | Geçici (iade olayı rezervasyondan önce işlendi); olaylar tamamlanınca yakınsar. Kalıcıysa `rebuild` |
| Türkçe karakter aramada eşleşmiyor | `asciifolding` yalnızca arama/indeks analizinde; `name.raw` sıralama için normalize edilmiş anahtardır. Mapping değişimi için rebuild |

## Bilinen sınırlar
Kafka'da sınırsız saklama (yerel), derin sayfalama yok (10 000 pencere), `PREPARING` durumu olay üretmediği için görünmez, rebuild durumu bellektedir (tek örnek),
dashboard verisi nihayetinde tutarlıdır (`dataAsOf` ile ölç).

# Güvenlik incelemesi — Milestone 9

Kapsam: tüm backend servisleri, gateway, Angular paneli, Docker/Compose, Kubernetes manifest'leri, CI hattı. Yöntem: kod incelemesi (hedefli aramalar), otomatik tarama (Trivy: sır/bağımlılık/yapılandırma/imaj),
canlı doğrulama (compose yığını) ve testler. Önceki milestone'lardaki kararlar: [ADR-010](../adr/010-authentication-and-authorization.md) (kimlik), [ADR-014](../adr/014-gateway-security.md) (gateway), [ADR-017](../adr/017-angular-admin-dashboard.md) (panel).

Durum anahtarı: **Düzeltildi** (bu milestone'da), **Kabul edildi** (bilinçli, gerekçeli), **Açık** (takip edilecek).

## Bulgular

| # | Bulgu | Önem | Durum |
|---|---|---|---|
| 1 | `/actuator/prometheus` uygulama portunda JWT istiyordu (Prometheus çekemiyordu) ve metrik/health ucu dış kapıyla aynı porttaydı | Orta | **Düzeltildi**: ayrı yönetim portu (9090), hosta yayınlanmaz; gateway dış kapısından `/actuator/*` okunamaz (smoke test doğrular) — [ADR-018](../adr/018-observability.md) |
| 2 | Swagger UI / OpenAPI kimliksiz erişilebilirdi (yerel kolaylık; production'da kapatılması yalnızca yorumdaydı) | Orta | **Düzeltildi**: Kubernetes ConfigMap'inde `SMARTLOGISTICS_SECURITY_PUBLIC_DOCS=false`, springdoc kapalı |
| 3 | Compose'ta uygulama konteynerleri tüm capability'lerle ve yazılabilir kök dosya sistemiyle çalışıyordu | Orta | **Düzeltildi**: `cap_drop: [ALL]`, `no-new-privileges`, `read_only: true` (+`/tmp` tmpfs); K8s'te aynı + Pod Security `restricted` |
| 4 | Panel konteyneri sağlıksız görünüyordu (`localhost` → IPv6, nginx yalnızca IPv4) — izleme/orkestrasyon yanlış karar verirdi | Düşük | **Düzeltildi** (M8'den kalma): healthcheck `127.0.0.1` |
| 5 | Yeni bir endpoint'in izin matrisi testine eklenmesi unutulursa fark edilmezdi (yalnızca başlangıç denetimi anotasyonun *varlığını* zorlar, hangi izni gerektirdiğini değil) | Orta | **Düzeltildi**: her serviste REST + izin sözleşmesi altın dosyası (`contracts/rest.txt`); fark = test kırılır |
| 6 | Olay sözleşmeleri için kırıcı değişiklik koruması yoktu (alan silme/yeniden adlandırma tüketicileri sessizce bozardı) | Orta | **Düzeltildi**: altın dosyalı event sözleşme testleri (üretici + tolerant tüketici), mutasyonla doğrulandı |
| 7 | Outbox'tan taşınan `traceparent` başlığı veritabanından okunuyordu (başlık enjeksiyonu riski) | Düşük | **Düzeltildi**: yazmadan önce katı W3C biçim doğrulaması; bozuk değer atılır (test) |
| 8 | CI/tedarik zinciri: action'lar sabit değil, tarama yok | Orta | **Düzeltildi**: SHA sabitleme, Trivy (imaj+depo), CodeQL, Dependabot — [ADR-019](../adr/019-ci-and-image-build.md) |
| 9 | Kök kullanıcı: imajlarda kullanıcı *adı* (K8s `runAsNonRoot` doğrulayamaz) | Düşük | **Düzeltildi**: sayısal UID 10001 (panel: 101) |
| 10 | Yönetim portu (9090) kimliksiz: koruma ağ izolasyonuna dayanır | Orta | **Kabul edildi**: compose'ta hosta yayınlanmaz; K8s NetworkPolicy yalnızca Prometheus'a izin verir. Ağ dışı ek koruma (mTLS/servis mesh) kapsam dışı |
| 11 | Altyapıya (PostgreSQL/Redis/Kafka/RabbitMQ/MongoDB/Elasticsearch) şifresiz bağlantı; Elasticsearch HTTP TLS kapalı | Orta | **Kabul edildi** (yerel/yalnızca iç ağ); production: yönetilen servis + TLS ya da mesh. K8s README'de belirtildi |
| 12 | JWT anahtar rotasyonu yok: servisler tek bir genel anahtarı dosyadan okur, `kid` ile çoklu anahtar/JWKS desteği yok | Orta | **Açık**: rotasyon = tüm servislerin yeniden dağıtımı ve açık oturumların sonlanması. Öneri: JWKS uç noktası + çift anahtar penceresi |
| 13 | Genel API için hız sınırı yalnızca kimlik uçlarında (gateway); diğer uçlarda yok | Düşük | **Kabul edildi**/kısmi: production Ingress `limit-rps` ekler; kullanıcı başına kota gelecek iş |
| 14 | Gateway'in varsayılan CORS izni `http://localhost:4200` (yapılandırmayla değişir) | Düşük | **Kabul edildi**: panel aynı origin'den proxy ile çalışır, CORS gerekmez; production'da `GATEWAY_CORS_ALLOWED_ORIGINS` boş/özel verilmeli |
| 15 | Panel CSP'sinde `style-src 'unsafe-inline'` (Angular Material) | Düşük | **Kabul edildi** ([ADR-017](../adr/017-angular-admin-dashboard.md)): betik yürütmeyi etkilemez |
| 16 | Temel imajlar sürüm etiketiyle sabit, özetle (digest) değil | Düşük | **Açık**: Dependabot etiketleri günceller; digest sabitleme sonraki iş |
| 17 | Kubernetes: `db-credentials` tek Secret nesnesi (her pod yalnızca kendi anahtarını alır ama RBAC ayrımı yok) | Düşük | **Açık**: servis başına ayrı Secret önerilir ([ADR-020](../adr/020-kubernetes-deployment.md)) |
| 18 | Kubernetes manifest'leri canlı kümede çalıştırılmadı | Bilgi | **Açık**: yalnızca statik doğrulama (kustomize, kubeconform `-strict`, Trivy) |
| 19 | Panel imajı **3 CRITICAL + 75 HIGH** açık taşıyordu (eski `nginx-unprivileged:1.27-alpine` tabanı) | Yüksek | **Düzeltildi**: taban `1.31.7-alpine` + `apk upgrade`; yeniden tarama: temiz |
| 20 | Backend imajlarında Alpine işletim sistemi paketlerinde HIGH açıklar (busybox, openssl) ve Kafka istemcisinin geçişli bağımlılıkları `lz4-java` 1.11.2 (CVE-2026-106451: geçici dosyadan kod çalıştırma), `snappy-java` 1.1.10.7 (CVE-2026-108106, -93451) | Yüksek | **Düzeltildi**: Dockerfile'da `apk upgrade`, parent POM'da `lz4-java 1.11.4` / `snappy-java 1.1.10.9` sabitlendi; 11 imajın tamamı yeniden tarandı: temiz |
| 21 | Bildirim tüketicisi tek iş parçacıklı ve retry bloklayıcı: bozuk adresli (`fail.example`) abonelikler her `OrderFailed` olayını bloklayıcı retry'li görevlere çoğaltıp **sağlıklı bildirimleri saatlerce geciktirebilir** (head-of-line blocking). Smoke test her koşuda kalıcı abonelik bırakıyordu; yük testi sonrası kuyrukta ~3300 mesaj birikti | Orta | **Kısmen düzeltildi**: smoke test artık kendi aboneliklerini siler. **Açık**: tasarım sınırı (ADR-014) — gecikmeli retry kuyruğu (RabbitMQ TTL/DLX) veya eşzamanlılık > 1 ile giderilebilir; `RabbitMQQueueBacklog` alarmı artık bunu gösterir |

## Doğrulanan, sorun bulunmayan alanlar
- **Kimlik/yetki:** RS256 sabit, `iss`/`aud`/süre doğrulaması, izin tabanlı yetki; her endpoint için izin matrisi testi (yetkisiz → 401, başka izin → 403, doğru izin → geçer); yetkilendirme gövde bağlamadan önce çalışır (400 sızıntısı yok); mağaza kapsamı sunucuda zorlanır.
- **Oturum:** refresh token dönüşümü + yeniden kullanım tespiti (aile iptali), 5 başarısız girişte 15 dk kilit, kimlik uçlarında hız sınırı, parola politikası, genel hata mesajı.
- **Enjeksiyon:** tüm SQL parametreli (`JdbcClient` adlandırılmış parametreler); dinamik parçalar (`ORDER BY` sütunu, `WHERE` kalıpları) beyaz listeden/sabit parçalardan oluşur — `JdbcSupport.orderBy` yalnızca izinli sütun adlarını kabul eder. Güvensiz deserileştirme (`ObjectInputStream`, default typing), `ProcessBuilder`/`Runtime.exec`, TLS doğrulama kapatma: **bulunmadı**.
- **Günlük:** token/parola/gizli yazan günlük satırı yok (aramalar: yalnızca kullanıcı kimliği ve sayaçlar loglanıyor); `correlationId` biçimi doğrulanır (log enjeksiyonu).
- **Sırlar:** depoda sır yok (Trivy `secret` taraması temiz), `.env`/`secrets/` git dışı, JWT özel anahtarı yalnızca Identity'de (compose secret / K8s ayrı Secret, `0400`).
- **Panel:** token yalnızca bellekte, refresh `sessionStorage`, Bearer yalnızca aynı-origin `/api/`, sıkı CSP, açık yönlendirme koruması.
- **Bağımlılıklar:** panel `npm audit --omit=dev` ve Trivy: yüksek/kritik bulgu yok. Java bağımlılıkları imaj taramasında (aşağıdaki sonuç).

## İmaj taraması sonucu
Üretim imajlarının tümü (10 backend + panel) **Trivy** ile (CRITICAL/HIGH, düzeltmesi olanlar) taranmıştır:

| İmaj | İlk tarama | Düzeltmeden sonra |
|---|---|---|
| `admin-dashboard` | 3 CRITICAL, 75 HIGH | **temiz** |
| 10 backend servisi | 0 CRITICAL, 7–10 HIGH (işletim sistemi paketleri + `lz4-java`/`snappy-java`) | **temiz** |

Taramanın değeri: bulgular (#19, #20) yalnızca imaj taramasıyla görünür oldu; bu yüzden CI'da her imaj için Trivy çalışır (CRITICAL kırar). Düzeltmesi henüz yayımlanmamış açıklar (`--ignore-unfixed`) rapora dahil değildir.

## Tekrarlanabilirlik
CI her değişiklikte aynı taramaları çalıştırır (`.github/workflows/ci.yml`). Yerelde: `docker run --rm -v /var/run/docker.sock:/var/run/docker.sock aquasec/trivy image smartlogistics/<servis>:dev`.

# ADR-017: Angular yönetim paneli — bellekte access token, aynı-origin nginx proxy, sıkı CSP

**Status:** Accepted (Milestone 8)

## Context
Operasyonlar (ürün, depo, stok, sipariş, sevkiyat, kullanıcı) bir panelden yürütülebilmelidir. Panel bir tarayıcı uygulamasıdır:
JWT'leri nerede tutacağı, API'ye nasıl ulaşacağı ve XSS'e karşı nasıl korunacağı güvenlik kararlarıdır. Yetkilendirme backend'dedir
(blueprint §4); arayüz yalnızca kullanıcıya gösterdiklerini düzenler.

## Decision
**Teknoloji:** Angular 22 (standalone bileşenler, signals, `OnPush`), Angular Material 22 (M3 teması), kesin TypeScript (`strict`, `strictTemplates`),
tembel yüklenen rotalar, birim testleri Vitest (`ng test`). Yazı tipleri ve simge fontu **kendi barındırılır** (`@fontsource/roboto`, `material-symbols`): dış istek yoktur.

**Token yönetimi**
- *Access token yalnızca bellektedir* (sayfa yenilenince kaybolur). `localStorage`'a yazılmaz.
- *Refresh token `sessionStorage`'dadır* (`sl.refresh`; sekme kapanınca silinir) ve her kullanımda **döner** (backend, ADR-010). Sayfa yenilenince oturum bununla
  açılış sırasında geri yüklenir (`provideAppInitializer`, guard'lardan önce). Tarayıcıda hiçbir parola saklanmaz.
- Refresh token tek kullanımlık olduğundan yenileme **tek uçuşlu**dur (eşzamanlı 401'ler aynı isteği paylaşır); yeniden kullanım tespiti oturum ailesini iptal edeceği için yarış kabul edilemez.
- Interceptor `Authorization: Bearer` başlığını **yalnızca aynı-origin `/api/` isteklerine** ekler (asla başka origin'e; login/refresh/logout'a da eklenmez).
  401'de oturum varsa bir kez yenileyip isteği tekrarlar; yenileme başarısızsa oturum sonlandırılır ve giriş sayfasına dönülür.
- Girişte dönüş adresi (`returnUrl`) yalnızca uygulama içi yol ise kullanılır (open-redirect koruması, `safeReturnUrl`).
- Yanlış kimlik bilgisinde tek genel mesaj gösterilir ("Invalid email or password."); sunucu `detail`'i yalnızca 400/404/409/503/504'te gösterilir, 5xx ayrıntıları gizlenir.

**Aynı origin, CORS yok:** üretim görüntüsü `nginx-unprivileged` (root olmayan, 8080) olup statik dosyaları sunar ve `/api/`'yi gateway'e **ters vekil** eder
(`GATEWAY_URL`, varsayılan `http://gateway-service:8080`). Geliştirmede `proxy.conf.json` aynı işi yapar. Tarayıcı tek origin görür; gateway'de CORS açmak gerekmez.

**Sıkı CSP ve başlıklar (nginx):** `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none';
base-uri 'self'; form-action 'self'; frame-ancestors 'none'`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`. Betik için `unsafe-inline` yoktur:
bu yüzden üretim derlemesinde *kritik CSS satır içi aktarımı kapalıdır* (`inlineCritical: false`; açıkken Angular bir `onload` işleyicisi enjekte eder ve CSP bunu engeller).
`style-src 'unsafe-inline'` Angular Material'ın dinamik stilleri içindir (kabul edilmiş, betik yürütmeyi etkilemez). Hash'li dosyalar `immutable` önbelleğe alınır; `index.html` `no-store`'dur.

**İzne dayalı arayüz yalnızca UX'tir:** gezinme ve düğmeler `AuthService.can(...)`'e göre gizlenir, rotalar `permissionGuard` ile korunur; ancak asıl denetim her zaman backend'dedir
(izinsiz çağrı 403 döner). Mağaza operatörü yalnızca kendi mağazasını görür/seçer (sunucu zorlar; arayüz seçimi daraltır).

**Kritik işlemler** onay diyaloğu ister (iptal, hazırlama/hazır, pasife alma, parola sıfırlama). Sipariş oluşturma ve stok düzeltme `Idempotency-Key` gönderir; çift tıklama çift kayıt üretmez.
Sipariş ve sevkiyat ayrıntı sayfaları, saga/olay asenkron olduğundan süreç bitene kadar 3 sn'de bir sessizce yenilenir. Durum yalnızca renkle değil **simge + metinle** gösterilir.

## Alternatives considered
- **Token'ı `localStorage`'da tutmak:** yenilemede oturumu korur ama herhangi bir XSS'te kalıcı çalınır. Bellek + `sessionStorage` (dönen, tek kullanımlık refresh) riski sınırlar.
- **HttpOnly çerez + BFF:** XSS'e karşı en iyisidir ama Identity ve gateway'de oturum/CSRF katmanı gerektirir (kapsam dışı; Milestone 9'da değerlendirilebilir).
- **Gateway'de CORS açıp paneli ayrı origin'den sunmak:** daha geniş saldırı yüzeyi ve yapılandırma; aynı-origin proxy daha basit ve güvenli.
- **NgRx:** bu boyutta gereksiz; signals + servisler yeterli.

## Consequences
- (+) Dış istek yok (CSP `'self'`), çevrimdışı/kapalı ağda çalışır; tek origin, CORS yüzeyi yok; panel kök olmayan kullanıcıyla çalışır.
- (+) Gerçek tarayıcıda uçtan uca doğrulanır (`npm run e2e`, Playwright + Chrome): giriş, ürün/depo/mağaza/stok, sipariş sagası → sevkiyat → teslim, iptal, kullanıcı, kısıtlı mağaza operatörü arayüzü, oturum kapatma ve **konsol/CSP hatası yok**.
- (−) Sayfa yenileme access token'ı sıfırlar (refresh ile sessizce geri gelir; sekme kapanınca oturum biter). XSS durumunda aynı sekmedeki token yine okunabilir: CSP ve Angular'ın otomatik kaçışı asıl savunmadır.
- (−) `style-src 'unsafe-inline'` gevşekliği vardır (Material). Üretimde TLS sonlandırma, HSTS ve gerçek CSP raporlama bu ADR'nin kapsamı dışındadır.
- (−) Listeler ve seçim kutuları ilk 200 kaydı yükler (ad/SKU ile arama ekranları daha büyük veri içindir); sayfalama/sıralama/filtreleme sunucu tarafıdır.
- (−) Bildirim zili 60 sn'de bir yoklar (WebSocket/SSE yok).

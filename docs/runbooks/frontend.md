# Runbook: Angular yönetim paneli

Tasarım ve güvenlik kararları: [ADR-017](../adr/017-angular-admin-dashboard.md). Kod: `frontend/admin-dashboard/`.

## Çalıştırma (compose)
```bash
docker compose up -d --build            # frontend servisi gateway sağlıklı olunca başlar
open http://localhost:4200              # giriş: .env -> IDENTITY_BOOTSTRAP_ADMIN_EMAIL / _PASSWORD
```
- Panel `127.0.0.1:4200`'e bağlanır (yalnızca yerel). nginx `/api/`'yi `GATEWAY_URL`'e (varsayılan `http://gateway-service:8080`) vekil eder; CORS gerekmez.
- Sağlık: `curl localhost:4200/healthz` → `ok`.
- **Gateway portu:** varsayılan host portu 8080'dir. Başka bir şey 8080'i kullanıyorsa `.env`'e `GATEWAY_PORT=8090` ekleyin (panel etkilenmez; API'yi doğrudan çağıranlar ve `scripts/smoke-test.sh http://localhost:8090` yeni portu kullanır).

## Geliştirme (canlı yenileme)
```bash
docker compose up -d --build                       # arka uç (frontend konteyneri 4200'ü kullanır: `docker compose stop frontend`)
cd frontend/admin-dashboard
npm ci
npm start                                          # http://localhost:4200, /api -> http://localhost:8080 (proxy.conf.json)
```
Gateway farklı portta ise `proxy.conf.json`'daki hedefi değiştirin (dosyayı commit etmeyin).

## Test
```bash
cd frontend/admin-dashboard
npm test -- --watch=false     # birim/bileşen testleri (Vitest)
npx ng build                  # üretim derlemesi (bütçe aşımı hata verir)
npm run e2e                   # gerçek Chrome ile uçtan uca (stack ayakta olmalı)
```
`npm run e2e` ortam değişkenleri: `BASE_URL` (varsayılan `http://localhost:4200`), `E2E_ADMIN_EMAIL`/`E2E_ADMIN_PASSWORD` (yoksa `.env`), `E2E_SCREENSHOTS=<dizin>` (ekran görüntüleri; hatada `fail-<adım>.png`),
`E2E_HEADED=1` (tarayıcıyı göster), `E2E_VERBOSE=1` (hatada tam Playwright çağrı günlüğü). Senaryo her çalıştırmada benzersiz kayıtlar oluşturur (veri biriktirir; temizlemez) ve ayrıca
bir mağaza operatörü kullanıcı hesabı açar. Kurulu Google Chrome gerekir (`channel: 'chrome'`).

## Sık sorunlar
| Belirti | Neden / çözüm |
|---|---|
| Giriş sonrası `429` / "Too many requests" | Gateway auth hız sınırı (~20/dk). Bir dakika bekleyin |
| Panel açılır ama liste/giriş `502`/`504` | Gateway sağlıksız ya da `GATEWAY_URL` yanlış: `docker compose ps gateway-service`, `docker compose logs frontend` |
| Sayfa beyaz, konsolda CSP hatası | CSP betik satır içi çalıştırmayı engeller. `angular.json` üretim `optimization.styles.inlineCritical` **false** kalmalı; satır içi `<script>` eklemeyin |
| Simgeler "dashboard", "inventory_2" gibi metin görünüyor | Simge fontu yüklenmedi: `/media/material-symbols-outlined-*.woff2` 200 dönüyor mu, `font-src 'self'` bozulmuş mu |
| Kategori/ürün/depo listesi yeni kaydı göstermiyor | Seçim listeleri önbelleklidir (`LookupService`); kayıt eklerken `invalidate()` çağrılır, yeni bir ekleme noktasında unutulmuş olabilir |
| Sevkiyat `Created`'da kalıyor | `READY` siparişin **Ready** işaretlenmesinden sonra olayla gelir (saniyeler); sayfa 3 sn'de bir yenilenir. Saga/olay gecikmesi için bkz. [dead-letter-queue.md](dead-letter-queue.md) |
| Dashboard boş / "rebuilding" | Raporlama read model'i yeniden kuruluyor ya da `report:read` izni yok: [search-and-reporting.md](search-and-reporting.md) |
| `npm run e2e` yeni Chrome bulamıyor | Google Chrome kurulu olmalı; ya da `playwright-core` ile `channel` değiştirin (`e2e/smoke.mjs`) |

## Bilinen sınırlar
Tek ortam (yerel), TLS/HSTS yok, i18n yok (arayüz İngilizce), bildirimler yoklama ile (60 sn), listelerde seçim kutuları ilk 200 kaydı yükler, mobil görünüm duyarlıdır ancak test edilmiş birincil hedef masaüstüdür.

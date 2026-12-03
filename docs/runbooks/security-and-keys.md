# Runbook: Kimlik, anahtarlar ve hesap işlemleri

Tasarım: [ADR-010](../adr/010-jwt-identity-and-authorization.md).

## İlk kurulum
```bash
cp .env.example .env                       # IDENTITY_BOOTSTRAP_ADMIN_EMAIL / _PASSWORD değerlerini değiştir
./scripts/generate-jwt-keys.sh             # secrets/jwt/{private,public}.pem (repoya GİRMEZ)
docker compose up -d --build
```
İlk yönetici yalnızca **hiç kullanıcı yokken** `.env`'den oluşturulur (parola politikasına uymalıdır: ≥12 karakter, harf+rakam, yaygın parola değil).
Sonradan `.env`'deki parolayı değiştirmek mevcut hesabı **etkilemez**; parolayı `POST /api/v1/auth/password` veya `POST /api/v1/users/{id}/password` ile değiştir.
`secrets/` ve `.env` `.gitignore`'dadır; Docker secret olarak özel anahtar yalnızca `identity-service`'e, genel anahtar diğerlerine bağlanır.

## Anahtar döndürme (tüm token'lar geçersiz olur)
```bash
./scripts/generate-jwt-keys.sh --force
docker compose up -d --force-recreate identity-service gateway-service product-service warehouse-service \
  inventory-service order-service shipment-service notification-service
```
Tek anahtar çifti vardır (`kid`/JWKS yok): döndürme sırasında **tüm access token'lar** geçersiz olur ve kullanıcılar yeniden girer (refresh token'lar
veritabanında kalır ama yeni access token imzalayabilmek için yeniden giriş gerekmez: `POST /auth/refresh` yeni anahtarla yeni access token üretir).
Üretimde anahtarı bir secret manager'dan ver ve JWKS ile çoklu anahtara geç.

## Kilitlenen hesap
5 başarısız girişten sonra hesap 15 dk kilitlenir (doğru parola bile reddedilir). Beklemek yeterlidir; hemen açmak için bir yönetici
`POST /api/v1/users/{id}/password` (parola sıfırlama kilidi de açar ve oturumları kapatır) veya `deactivate` + `activate` yapar.

## Oturum/erişim iptali
| İstek | Etki |
|---|---|
| Kullanıcıyı devre dışı bırak (`deactivate`) | Tüm refresh token'lar iptal; yeni giriş/yenileme reddedilir. Mevcut access token **en çok 15 dk** geçerli kalır |
| Rol değiştir (`PUT /users/{id}/roles`) | Oturumlar kapanır; yeni izinler yeniden girişte token'a girer |
| Parola değiştir/sıfırla | Tüm oturumlar kapanır |
| Refresh token yeniden kullanımı | Oturum ailesinin tamamı iptal (`REUSE_DETECTED`, `WARN` logu `reuse detected`) |

Son aktif yönetici devre dışı bırakılamaz/rolü düşürülemez; yönetici kendi hesabını devre dışı bırakamaz.

## Hız sınırı (429)
Gateway `login/refresh/logout` için IP başına sürekli ≈20 istek/dk, ani en fazla 10 istek izin verir (`GATEWAY_AUTH_RATE_*` ayarlarıyla değişir).
429 alan istemci beklemelidir. Redis erişilemezse sınırlayıcı **açık kalır** (login yine çalışır; hesap kilidi koruma sağlar).

## Sorun giderme
- Servis `public-key-location must be set` veya anahtar bulunamadı diyerek başlamıyor → `./scripts/generate-jwt-keys.sh` çalıştırıldı mı, `docker compose config` secret yollarını gösteriyor mu?
- Tüm istekler 401 → gateway ve servisler **aynı** genel anahtarı kullanıyor mu (anahtar döndürmeden sonra hepsini yeniden oluştur)?
- Servis `ControllerSecurityAudit` hatasıyla başlamıyor → yeni bir endpoint'e `@RequiresPermission` eklenmemiş.

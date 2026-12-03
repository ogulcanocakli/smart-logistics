# ADR-010: JWT tabanlı kimlik, rol/izin yetkilendirmesi ve katmanlı güvenlik

**Status:** Accepted (Milestone 6)

## Context
Tüm servisler kimliksiz çalışıyordu. Gereksinimler: yetkisiz kullanıcı korumalı API'ye ulaşamamalı; stok düzeltmesi gibi işlemler rolle
sınırlanmalı; mağaza operatörü yalnızca kendi mağazasının verisini görmeli; kimlik bilgileri ve token'lar sızmamalı; sırlar repoda olmamalı.

## Decision

**Kimlik sağlayıcı:** `identity-service` (port 8086, `identity_db`). Kullanıcı, rol, izin, refresh token ve giriş denemeleri burada.

**Access token:** JWT, **RS256**. Özel anahtar yalnızca Identity'de; diğer tüm servisler ve gateway **genel anahtarla** doğrular
(bir servisin ele geçirilmesi token üretme yetkisi vermez). Ömür 15 dk. Talepler: `sub` (kullanıcı id), `email`, `roles`, `permissions`,
`storeId` (yalnızca mağazaya bağlı kullanıcılar), `iss`, `aud`, `jti`, `iat`, `exp`. Doğrulama: yalnızca RS256 (alg `none` ve
HS256/genel-anahtar karışıklığı saldırıları reddedilir), imza, `exp/nbf` (30 sn sapma), `iss`, `aud`. Kod: `shared/security`
(`JwtValidation`); gateway reaktif olduğu için aynı kuralları kendi sınıfında uygular ve aynı saldırı seti ile test edilir.

**Refresh token:** opaque, 256 bit rastgele; veritabanında yalnızca **SHA-256 özeti**. Her kullanımda **rotasyon**; her oturum bir
`family_id` taşır. Zaten rotasyona uğramış bir token tekrar sunulursa (çalınma belirtisi) **ailenin tamamı iptal edilir**
(`REUSE_DETECTED`). Eşzamanlı iki yenileme isteğinde tam olarak biri kazanır (kosullu UPDATE); kaybedenler yeniden kullanım sayılır
(sıkı politika). Rol/parola değişimi, devre dışı bırakma ve parola sıfırlama kullanıcının tüm oturumlarını kapatır.

**Giriş güvenliği:** BCrypt (delegating encoder, strength 12; hash `{bcrypt}` önekli, algoritma değişimine hazır), parola politikası
(≥12 karakter, harf+rakam, yaygın parola kara listesi, e-posta içermeme), 5 başarısız denemede 15 dk kilit (doğru parola bile kilit
süresince reddedilir; başarılı giriş sayacı sıfırlar). Yanlış parola, bilinmeyen e-posta, pasif ve kilitli hesap **aynı 401 gövdesini**
döner (kullanıcı keşfi önlenir); bilinmeyen e-postada da sahte bir hash karşılaştırılır (zamanlama farkı kapatılır). Parola/token hiçbir
yerde loglanmaz (log testi ile doğrulanır). İlk yönetici yalnızca kullanıcı yokken ortamdan (`IDENTITY_BOOTSTRAP_ADMIN_*`) oluşturulur;
repoda sabit parola yoktur.

**Yetkilendirme modeli:** 5 sabit rol (`ADMIN`, `LOGISTICS_MANAGER`, `WAREHOUSE_OPERATOR`, `STORE_OPERATOR`, `REPORT_VIEWER`) → izinler
(`product:write`, `inventory:adjust`, `order:cancel`, …). Rol→izin eşlemesi Identity şemasında tohumlanır; kodda `Permissions` sabitleri
ile aynı kümeyi içerdiği **test edilir**. Servisler rolü değil **izni** kontrol eder:
- Her endpoint `@RequiresPermission(Permissions.X)` taşır. Açılışta `ControllerSecurityAudit`, korumasız bir endpoint varsa **uygulamayı başlatmaz**.
- `PermissionCheckInterceptor` izni, istek gövdesi/yol parametresi çözülmeden **önce** kontrol eder: yetkisiz kullanıcı geçersiz gövdeyle
  400 (ve şema ayrıntısı) değil 403 alır. `@PreAuthorize` ikinci katman olarak durur.
- 401/403 gövdeleri RFC 9457 Problem Details; hata yakalayıcıları 403'ü 500'e çevirmesin diye `SecurityExceptionPassThroughAdvice`.
- **Satır bazlı yetki:** `storeId` talepli kullanıcı yalnızca kendi mağazasının sipariş/sevkiyatını görür. Başka mağazanın kaynağı **404**
  döner (varlığı belli edilmez), liste kendi mağazasına daraltılır, başka mağaza adına sipariş açmak 403. Bozuk `storeId` talebi
  "kapsamsız" sayılmaz, hiçbir mağazayla eşleşmez.
- Denetim izi gerçek kullanıcıyı (e-posta) yazar (`order_status_history.actor` vb.).

**Gateway:** kenarda kimlik doğrulama (geçerli JWT yoksa 401, arka uca hiç gitmez). Kimliksiz yalnızca `POST /auth/login|refresh|logout`,
sağlık/info ve CORS preflight. Diğer actuator uçları kapalı. Auth uçlarında IP başına Redis hız sınırı (sürekli ≈20 istek/dk, ani en fazla 10 istek; aşımda 429).
Gateway yetki **vermez**; ayrıntılı kontrol servislerdedir ve her servis token'ı yeniden doğrular (gateway atlansa bile korunur).

**Anahtar yönetimi:** `scripts/generate-jwt-keys.sh` yerelde üretir; `/secrets/` `.gitignore`'dadır. Compose'ta Docker secret olarak
bağlanır: özel anahtar yalnızca `identity-service`'e, genel anahtar diğerlerine.

## Alternatives considered
- **Opak oturum token'ı + merkezi introspection:** anında iptal sağlar ama her istekte Identity'ye bağımlılık (bağlılık/gecikme).
- **HS256 paylaşılan sır:** her servis token üretebilir; sızıntı yüzeyi büyük.
- **Spring Authorization Server / Keycloak:** tam OAuth2/OIDC sunar; bu proje kapsamı için ağır. İleride `iss`/JWKS ile geçiş yolu açıktır.
- **Yalnızca gateway'de yetkilendirme:** servislere ağ içinden doğrudan erişimde koruma kalmaz.

## Consequences
- (+) Servisler Identity'den bağımsız çalışır (yerel doğrulama); özel anahtar tek noktada.
- (+) Güvenlik kuralları test edilir: saldırı token'ları, izin matrisi (her endpoint için 401/403/izinli), IDOR, mutasyon doğrulamaları.
- (−) **Access token anında iptal edilemez** (en çok 15 dk). Rol değişiminde izinler token yenilenene/yeniden girişe kadar eskidir; refresh oturumları kapatıldığı için en geç 15 dk içinde etkili olur.
- (−) Tek anahtar çifti, `kid`/JWKS yok: anahtar döndürmek tüm token'ları geçersiz kılar (kullanıcılar yeniden girer). Üretimde JWKS + çoklu anahtar önerilir.
- (−) Hız sınırlayıcı Redis erişilemezse **açık kalır** (erişilebilirlik tercihi; hesap kilidi yine koruma sağlar). IP anahtarı NAT arkasındaki kullanıcıları ortak sayar.
- (−) MFA, parola sıfırlama e-postası ve self-servis kayıt yok (kapsam dışı). `public-docs: true` yalnızca yerel geliştirme içindir; üretimde `false`.

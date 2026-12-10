# ADR-019: CI hattı ve konteyner imajı — sabitlenmiş action'lar, jlink'li küçük çalışma zamanı, tarama

**Status:** Accepted (Milestone 9)

## Context
"Temel akışlar otomatik testli ve tekrarlanabilir şekilde deploy edilebilir olmalı" (M9 kabul kriteri). Bunun için her değişiklikte derleme + test + imaj + güvenlik taraması çalışmalı; imajlar küçük, root olmayan ve
Kubernetes'in `runAsNonRoot` doğrulamasını geçecek biçimde üretilmelidir. CI hattının kendisi de bir tedarik zinciri yüzeyidir.

## Decision
**GitHub Actions** (`.github/workflows/`):
- `ci.yml` (her push/PR): `backend` (`./mvnw verify`: birim + Testcontainers entegrasyon testleri), `frontend` (Vitest, üretim derlemesi — bütçe aşımı hata verir, `npm audit --omit=dev`), `config` (compose, Prometheus/alarm, pano JSON, Kubernetes
  kustomize + kubeconform `-strict`, ShellCheck), `images` (10 servis matris, derle + **Trivy**: düzeltmesi olan CRITICAL bulgu build'i kırar), `image-frontend`, `repo-scan` (Trivy: sır, bağımlılık, yapılandırma hataları).
- `e2e.yml` (gece + elle): tüm yığın `docker compose up --wait`, `smoke-test.sh` ve tarayıcı E2E. Ağır olduğu için her PR'da değil.
- `codeql.yml`: Java ve JavaScript/TypeScript statik analizi (PR + haftalık). `dependabot.yml`: Maven, npm, Docker, Actions (Spring Boot/Cloud major/minor **hariç**: ADR-003 uyumluluk matrisi elle güncellenir).
- **Tüm action'lar tam commit SHA'sına sabitlenmiştir** (sürüm yorumda); etiketler taşınabilir, SHA taşınamaz. Dependabot SHA'ları günceller. İzinler en az: `contents: read` (CodeQL yalnızca `security-events: write`). Hiçbir iş sır kullanmaz; CI için `scripts/ci-env.sh` rastgele geçici değerler üretir.
- `concurrency` ile aynı dalın eski koşuları iptal edilir.

**İmaj (`infrastructure/docker/spring-service.Dockerfile`, tüm servisler için tek parametrik dosya):**
- Katmanlı jar (`jarmode=tools extract --layers`): bağımlılıklar ayrı katman; kod değişince yalnızca ince katman yeniden gönderilir.
- **jlink**: `jdeps` ile uygulamanın kullandığı modüller bulunur, üzerine sabit bir taban (TLS, zip, yönetim, locale) eklenip özel küçük bir JRE üretilir; çalışma zamanı `alpine` tabanındadır. Sonuç: identity-service **382 MB → 223 MB (%42)**.
- **Sayısal root olmayan kullanıcı** (`10001`): Kubernetes `runAsNonRoot`, kullanıcı *adını* doğrulayamaz; sayısal UID gerekir. Tabanlar sürüm sabitli (`eclipse-temurin:21.0.13.1_2-jdk-alpine-3.24`, `alpine:3.24`).
- OCI etiketleri (`org.opencontainers.image.*`), `REVISION`/`VERSION` build argümanları. Panel imajı `nginx-unprivileged` + açık `USER 101`.

## Alternatives considered
- **`eclipse-temurin:*-jre-alpine` olduğu gibi:** daha basit ama ~120 MB daha büyük; jlink bakım yükü küçük (modül listesi otomatik).
- **GraalVM native image:** başlangıç/bellek kazancı büyük ama Spring Boot 4 + Hibernate/Kafka/OTel için yansıma ipuçları ve uzun derleme süresi; bu aşamada risk/getiri uygun değil.
- **Distroless:** kabuk yok → compose `CMD-SHELL` sağlık denetimleri ve hata ayıklama zorlaşır; alpine + jlink benzer küçüklüğü verir.
- **Action'ları `@v4` etiketiyle kullanmak:** kolay ama etiket yeniden yazılırsa kötü kod çalışır (tedarik zinciri).
- **Her PR'da tam yığın E2E:** ~7 GB RAM ve uzun süre; gece koşusu + yerel `smoke-test.sh` dengesi seçildi.

## Consequences
- (+) Her değişiklik derlenir, test edilir, imaj olarak taranır; yapılandırma hataları (compose, K8s, Prometheus) merge'den önce yakalanır.
- (+) Daha küçük imajlar: daha hızlı çekme/dağıtım ve daha küçük saldırı yüzeyi.
- (−) jlink modül listesi `jdeps` kapsamındadır; çalışma zamanında yansımayla yüklenen nadir bir modül eksik kalırsa `NoClassDefFoundError` verir: tabana eklenir (Dockerfile'daki liste).
- (−) CI hattı henüz bir GitHub deposunda çalıştırılmadı (depo oluşturulmadı); workflow'lar `actionlint` ile doğrulandı ve komutları yerelde denendi. İlk gerçek koşuda ince ayar gerekebilir.
- (−) Trivy Maven bağımlılıklarını `pom.xml`'den değil imajdaki jar'lardan tarar (Maven Central hız sınırı).
- (−) İmajlar henüz bir registry'ye itilmiyor (yayın hattı ve sürümleme sonraki iş).

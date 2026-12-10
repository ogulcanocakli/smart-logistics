# ADR-020: Kubernetes dağıtımı — Kustomize, kısıtlı Pod güvenliği, varsayılan-reddet NetworkPolicy

**Status:** Accepted (Milestone 9)

## Context
Platform tek compose dosyasıyla yerelde çalışıyor; "tekrarlanabilir şekilde deploy edilebilir" olması için bildirimsel bir üretim hedefi gerekir. 10 servis + panel + izleme aynı kuralları paylaşır (aynı güvenlik bağlamı, probe'lar, kaynaklar);
durumlu altyapı (PostgreSQL, Kafka, …) üretimde genellikle yönetilen servistir.

## Decision
**Kustomize** (`infrastructure/kubernetes/`): `base` (uygulama katmanı) + `monitoring` + `overlays/{dev,production}`. Ek araç gerekmez (`kubectl kustomize`); Helm'e göre sade, ortam farkları yama olarak okunur.
Pano/alarm/DB başlatma dosyaları compose ile **paylaşılır** (tek doğruluk kaynağı), bu yüzden render `--load-restrictor=LoadRestrictionsNone` ile yapılır (`scripts/k8s-render.sh`).

**Dağıtım ve sağlık.** `RollingUpdate` (`maxUnavailable: 0`), startup/liveness/readiness probe'ları **yönetim portundan** (9090, ADR-018), `preStop` bekleme + Spring graceful shutdown (45 sn). Servis hizmet adları compose ile aynıdır
(`postgres`, `kafka`, …): uygulama yapılandırması iki ortamda aynı kalır. `enableServiceLinks: false` (Kubernetes'in `KAFKA_PORT=tcp://…` gibi değişkenleri Kafka imajını bozmasın).

**Güvenlik (en az yetki).**
- Namespace **Pod Security `restricted`** (enforce): root olmayan, ayrıcalık yükseltme yok, tüm capability'ler düşük, seccomp `RuntimeDefault`.
- Uygulama podları: sayısal UID (10001), `readOnlyRootFilesystem` (yazılabilir `/tmp` emptyDir), kaynak istek/limit, ServiceAccount token'ı bağlanmaz.
- **NetworkPolicy varsayılan-reddet** (giriş + çıkış); açılanlar: Ingress→panel, panel→gateway, gateway→servisler (yalnızca 8081–8089), uygulama→altyapı **portları**, Prometheus→yönetim portu, DNS. Servisler birbirini HTTP ile çağırmaz (olaylar Kafka'dan).
- **Dışarıya yalnızca panel** (Ingress, TLS + HSTS + hız sınırı); gateway Ingress'te yoktur, panel `/api`'yi aynı origin üzerinden vekiller (ADR-017).
- **Sırlar repoda değil**: `Secret` adları/anahtarları sözleşmedir (README); yerelde `scripts/k8s-create-secrets.sh`, üretimde External Secrets/Sealed Secrets. JWT özel anahtarı ayrı Secret'tadır ve **yalnızca Identity** podunda `0400` ile bağlanır.

**Ölçek ve dayanıklılık (production).** 2+ kopya, CPU'ya göre HPA (2–6/4), `PodDisruptionBudget (minAvailable: 1)`, `topologySpreadConstraints` (düğümlere yayılım), kalıcı Prometheus/Grafana PVC, trace örnekleme %10.
**Dev**: tek kopya altyapı StatefulSet'leri ve başlatma işleri (kafka-init, elasticsearch-init) yerel kümede tam yığını ayağa kaldırır.

## Alternatives considered
- **Helm chart:** şablon dili ve değer dosyaları gerektirir; bu boyutta Kustomize yeterli ve denetlemesi kolay. İleride paketleme gerekirse chart'a çevrilebilir.
- **Altyapıyı üretim overlay'ine de koymak:** durumlu servisleri (Kafka/PostgreSQL/Elasticsearch) tek kopya Deployment'larla işletmek yanlış güven verir; operatör/yönetilen servis doğru yoldur.
- **Servis mesh (mTLS):** pod-pod şifreleme için ideal; ayrı bir operasyonel yük (Istio/Linkerd), kapsam dışı. Şimdilik NetworkPolicy ile ağ ayrımı.
- **Ingress'te gateway'i de açmak:** yüzeyi büyütür; panel tek giriş noktasıdır. API istemcileri için ayrı bir Ingress eklenebilir.

## Consequences
- (+) Tek komutla (`k8s-render.sh dev | kubectl apply -f -`) tam yığın; üretim farkları yama olarak görünür; güvenlik duruşu varsayılan.
- (+) Statik doğrulama CI'da: kustomize build + `kubeconform -strict` (bir etiket girintisi hatasını yakaladı) + Trivy misconfig.
- (−) **Manifest'ler canlı bir kümede uygulanmadı** (yalnızca statik doğrulama; yerelde Kubernetes kümesi yoktu). Özellikle `restricted` profilinde üçüncü taraf altyapı imajlarının root olmayan çalışması ilk uygulamada izlenmelidir.
- (−) NetworkPolicy altyapı egress'inde hedef IP kısıtlamaz (dış altyapı olabileceği için yalnızca port); üretimde `ipBlock` ile daraltılmalıdır.
- (−) `db-credentials` tek Secret nesnesidir (her pod yalnızca kendi anahtarını alır ama RBAC ayrımı yoktur): üretimde servis başına ayrı Secret önerilir.
- (−) HPA için metrics-server ve Ingress için ingress-nginx + cert-manager kümede kurulu varsayılır.

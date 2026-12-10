# Kubernetes

Tasarım ve gerekçeler: [ADR-020](../../docs/adr/020-kubernetes-deployment.md). Kustomize ile (`kubectl kustomize`, ek araç yok).

```
infrastructure/kubernetes/
├── base/              # namespace (Pod Security "restricted"), ConfigMap, NetworkPolicy'ler, 10 servis + panel (Deployment/Service/ServiceAccount)
├── monitoring/        # Jaeger, Prometheus (pod keşfi), Grafana — pano/alarm dosyaları docker-compose ile PAYLAŞILIR (infrastructure/monitoring)
└── overlays/
    ├── dev/           # yerel küme: base + monitoring + TEK KOPYA altyapı (PostgreSQL, Kafka, RabbitMQ, Redis, MongoDB, Elasticsearch)
    └── production/    # 2+ kopya, HPA, PDB, topoloji yayılımı, TLS'li Ingress, kalıcı izleme depolaması; altyapı YOK (yönetilen servis)
```

## Yerel kümede çalıştırma (kind / minikube / Docker Desktop Kubernetes)
```bash
# 1) İmajlar kümenin görebileceği yerde olmalı (kind: kind load docker-image ...; Docker Desktop: yerel imajlar görünür)
docker compose build                                   # smartlogistics/<servis>:dev imajları
# 2) Sırlar (.env ve secrets/jwt/'den; repoda sır yoktur)
./scripts/generate-jwt-keys.sh && cp -n .env.example .env
./scripts/k8s-create-secrets.sh
# 3) Uygula
./scripts/k8s-render.sh dev | kubectl apply -f -
kubectl -n smartlogistics get pods -w
# 4) Eriş
kubectl -n smartlogistics port-forward svc/admin-dashboard 4200:8080     # http://localhost:4200
kubectl -n smartlogistics port-forward svc/grafana 3000:3000
kubectl -n smartlogistics port-forward svc/jaeger 16686:16686
```
`scripts/k8s-render.sh`, `kubectl kustomize --load-restrictor=LoadRestrictionsNone` çağırır: pano/alarm/DB başlatma dosyaları compose ile paylaşıldığından kök dışından okunur (tek doğruluk kaynağı).
`kubectl apply -k` bu bayrağı desteklemez, bu yüzden betikten geçirin.

## Üretim benzeri kullanım
1. **Altyapıyı hazırlayın** (bu overlay'de yoktur): PostgreSQL (servis başına ayrı veritabanı/kullanıcı: `infrastructure/postgres/init` betiği örnektir), Kafka (`*.events` konuları 3 bölüm + `.DLT`, olay konularında `retention.ms=-1`,
   bkz. `overlays/dev/infra/infra.yaml` → `kafka-init`), RabbitMQ, Redis, MongoDB, Elasticsearch (+ `sl_search` rol/kullanıcısı, bkz. `elasticsearch-init`). Adresler uygulama ortam değişkenleriyle gelir:
   hizmet adlarını (`postgres`, `kafka`, …) kümede `ExternalName` Service ile dış uca yönlendirebilir ya da Deployment'lardaki `*_URL`/`KAFKA_BOOTSTRAP_SERVERS` değerlerini yamalayabilirsiniz.
2. **Sırları bir sır yöneticisinden sağlayın** (aşağıda), `scripts/k8s-create-secrets.sh`'i üretimde kullanmayın.
3. `overlays/production/kustomization.yaml` içinde `images:` (registry + sürüm; `latest` yok), `ingress.yaml` içinde alan adı ve ClusterIssuer'ı düzenleyin.
4. NetworkPolicy `allow-app-egress-to-infrastructure` altyapıya **yalnızca port** kısıtıyla izin verir (hedef IP serbest, dış altyapı olabileceği için). Dış altyapının CIDR'ini biliyorsanız `ipBlock` ile daraltın.
5. `./scripts/k8s-render.sh production | kubectl apply -f -`

## Sırlar (repoda yok)
Aşağıdaki `Secret`'lar namespace'te bulunmalıdır (adlar ve anahtarlar manifest'lerle sözleşmedir; `scripts/k8s-create-secrets.sh` yerel kümede üretir):

| Secret | Anahtarlar | Kullanan |
|---|---|---|
| `db-credentials` | `IDENTITY_DB_PASSWORD`, `PRODUCT_DB_PASSWORD`, `WAREHOUSE_DB_PASSWORD`, `INVENTORY_DB_PASSWORD`, `ORDER_DB_PASSWORD`, `SHIPMENT_DB_PASSWORD`, `NOTIFICATION_DB_PASSWORD`, `REPORTING_DB_PASSWORD` | her servis yalnızca kendi anahtarını ortam değişkeni olarak alır (`secretKeyRef`); ancak tek Secret nesnesidir, RBAC ayrımı yoktur: üretimde servis başına ayrı Secret önerilir |
| `postgres-credentials` | `POSTGRES_USER`, `POSTGRES_PASSWORD` | yalnızca dev PostgreSQL |
| `redis-credentials` | `REDIS_PASSWORD` | gateway, inventory, Redis |
| `rabbitmq-credentials` | `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | notification, RabbitMQ |
| `mongo-credentials` | `MONGO_ROOT_USER`, `MONGO_ROOT_PASSWORD`, `SHIPMENT_MONGO_PASSWORD` | shipment, MongoDB |
| `elasticsearch-credentials` | `ELASTIC_PASSWORD`, `SEARCH_ES_PASSWORD` | search, Elasticsearch |
| `identity-bootstrap` | `IDENTITY_BOOTSTRAP_ADMIN_EMAIL`, `IDENTITY_BOOTSTRAP_ADMIN_PASSWORD` | identity (ilk yönetici) |
| `jwt-public-key` | `public.pem` | tüm servisler (`/run/secrets/jwt`) |
| `jwt-private-key` | `private.pem` | **yalnızca identity** (`/run/secrets/jwt-private`) |
| `grafana-credentials` | `GF_SECURITY_ADMIN_PASSWORD` | Grafana |

Üretimde önerilen yol: **External Secrets Operator** (Vault / AWS Secrets Manager / GCP Secret Manager) ya da **Sealed Secrets**. Örnek (ESO; CRD kümede kurulu olmalıdır):
```yaml
apiVersion: external-secrets.io/v1
kind: ExternalSecret
metadata: {name: redis-credentials, namespace: smartlogistics}
spec:
  refreshInterval: 1h
  secretStoreRef: {kind: ClusterSecretStore, name: vault}
  target: {name: redis-credentials}
  data:
    - {secretKey: REDIS_PASSWORD, remoteRef: {key: smartlogistics/redis, property: password}}
```
Sırlar günlüğe yazılmaz; JWT özel anahtarı yalnızca Identity podunda bağlanır ve `0400` izniyle.

## Güvenlik özeti
Namespace Pod Security `restricted`; tüm uygulama podları: root olmayan sayısal UID, `readOnlyRootFilesystem`, tüm capability'ler düşük, `seccomp: RuntimeDefault`, ServiceAccount token'ı bağlanmaz (Prometheus hariç),
kaynak istek/limitleri, startup/liveness/readiness probe'ları (yönetim portu 9090'dan). NetworkPolicy: varsayılan **hepsini reddet**; yalnızca gateway→servisler, panel→gateway, ingress→panel, uygulama→altyapı portları, Prometheus→yönetim portu açıktır.
Dışarıya yalnızca panel (Ingress, TLS + HSTS) açılır; gateway ve servisler Ingress'te yoktur.

## Doğrulama (CI ve yerel)
```bash
for o in dev production; do ./scripts/k8s-render.sh $o > /tmp/$o.yaml; done
docker run --rm -v /tmp:/m ghcr.io/yannh/kubeconform:v0.8.0 -strict -summary -kubernetes-version 1.33.0 /m/dev.yaml /m/production.yaml
```
**Bu manifest'ler yalnızca statik olarak doğrulanmıştır** (kustomize build, kubeconform `-strict`, Trivy misconfig taraması, Secret anahtar sözleşmesi çapraz kontrolü). Canlı bir kümede uygulanmamıştır; ilk uygulamada
özellikle üçüncü taraf altyapı imajlarının (`restricted` profilinde root olmayan çalışma) davranışını izleyin. Bilinen Trivy bulguları: `KSV-0125` (imajlar yalnızca güvenilir registry'den olmalı — üretimde imajları özel registry'ye yansıtın),
`KSV-0109/01010` (ConfigMap'teki başlatma betikleri "PASSWORD" kelimesini içerir; parolalar değil, ortam değişkeni adlarıdır), `KSV-0014` (yalnızca dev altyapı).

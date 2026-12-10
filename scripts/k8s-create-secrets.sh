#!/usr/bin/env bash
# YEREL kume icin Secret'lari .env ve secrets/jwt/'den olusturur (idempotent). Repoda sir YOKTUR.
# Uretimde bu betigi KULLANMAYIN: sirlari bir sir yoneticisinden (External Secrets / Sealed Secrets / Vault) saglayin
# (infrastructure/kubernetes/README.md "Sirlar").   Kullanim: scripts/k8s-create-secrets.sh [namespace]
set -euo pipefail
cd "$(dirname "$0")/.."
ns="${1:-smartlogistics}"
[ -f .env ] || { echo ".env not found (cp .env.example .env)" >&2; exit 1; }
[ -f secrets/jwt/private.pem ] || { echo "secrets/jwt missing: run scripts/generate-jwt-keys.sh" >&2; exit 1; }
set -a; . ./.env; set +a

kubectl get namespace "$ns" >/dev/null 2>&1 || kubectl create namespace "$ns"

apply() { kubectl -n "$ns" create secret generic "$@" --dry-run=client -o yaml | kubectl -n "$ns" apply -f - >/dev/null; echo "secret/$1"; }

apply db-credentials \
  --from-literal=IDENTITY_DB_PASSWORD="$IDENTITY_DB_PASSWORD" --from-literal=PRODUCT_DB_PASSWORD="$PRODUCT_DB_PASSWORD" \
  --from-literal=WAREHOUSE_DB_PASSWORD="$WAREHOUSE_DB_PASSWORD" --from-literal=INVENTORY_DB_PASSWORD="$INVENTORY_DB_PASSWORD" \
  --from-literal=ORDER_DB_PASSWORD="$ORDER_DB_PASSWORD" --from-literal=SHIPMENT_DB_PASSWORD="$SHIPMENT_DB_PASSWORD" \
  --from-literal=NOTIFICATION_DB_PASSWORD="$NOTIFICATION_DB_PASSWORD" --from-literal=REPORTING_DB_PASSWORD="$REPORTING_DB_PASSWORD"
apply postgres-credentials --from-literal=POSTGRES_USER="$POSTGRES_USER" --from-literal=POSTGRES_PASSWORD="$POSTGRES_PASSWORD"
apply redis-credentials --from-literal=REDIS_PASSWORD="$REDIS_PASSWORD"
apply rabbitmq-credentials --from-literal=RABBITMQ_USER="$RABBITMQ_USER" --from-literal=RABBITMQ_PASSWORD="$RABBITMQ_PASSWORD"
apply mongo-credentials --from-literal=MONGO_ROOT_USER="$MONGO_ROOT_USER" --from-literal=MONGO_ROOT_PASSWORD="$MONGO_ROOT_PASSWORD" \
  --from-literal=SHIPMENT_MONGO_PASSWORD="$SHIPMENT_MONGO_PASSWORD"
apply elasticsearch-credentials --from-literal=ELASTIC_PASSWORD="$ELASTIC_PASSWORD" --from-literal=SEARCH_ES_PASSWORD="$SEARCH_ES_PASSWORD"
apply identity-bootstrap --from-literal=IDENTITY_BOOTSTRAP_ADMIN_EMAIL="$IDENTITY_BOOTSTRAP_ADMIN_EMAIL" \
  --from-literal=IDENTITY_BOOTSTRAP_ADMIN_PASSWORD="$IDENTITY_BOOTSTRAP_ADMIN_PASSWORD"
apply grafana-credentials --from-literal=GF_SECURITY_ADMIN_PASSWORD="$GRAFANA_ADMIN_PASSWORD"
# Genel anahtar tum servislerde; OZEL anahtar yalnizca Identity'de (ayri Secret, yalnizca o pod baglar)
apply jwt-public-key --from-file=public.pem=secrets/jwt/public.pem
apply jwt-private-key --from-file=private.pem=secrets/jwt/private.pem
echo "Done. Next: scripts/k8s-render.sh dev | kubectl apply -f -"

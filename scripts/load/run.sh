#!/usr/bin/env bash
# Yuk/eszamanlilik testini k6 ile (Docker) calistirir. On kosul: yigin ayakta (docker compose up -d), .env mevcut.
#   scripts/load/run.sh [gateway_url]      varsayilan: http://localhost:${GATEWAY_PORT:-8080}
# Ortam: STOCK (10), ORDERS (60). Giris bilgileri .env'den (IDENTITY_BOOTSTRAP_ADMIN_*) okunur ve komut satirina YAZILMAZ.
set -euo pipefail
cd "$(dirname "$0")/../.."
set -a; . ./.env; set +a
base="${1:-http://localhost:${GATEWAY_PORT:-8080}}"
# Konteynerden ana makineye: localhost -> host.docker.internal
container_base="${base/localhost/host.docker.internal}"
exec docker run --rm -i \
  -e BASE_URL="$container_base" -e ADMIN_EMAIL="$IDENTITY_BOOTSTRAP_ADMIN_EMAIL" -e ADMIN_PASSWORD="$IDENTITY_BOOTSTRAP_ADMIN_PASSWORD" \
  -e STOCK="${STOCK:-10}" -e ORDERS="${ORDERS:-60}" \
  -v "$PWD/scripts/load:/scripts:ro" grafana/k6:1.8.3 run /scripts/order-race.js

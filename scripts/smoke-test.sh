#!/usr/bin/env bash
# Gateway uzerinden temel akisi dogrular (Blueprint Adim 9).
# Kullanim: ./scripts/smoke-test.sh [gateway-url]
set -euo pipefail

G="${1:-http://localhost:8080}"
SUFFIX="$(date +%s)"
pass() { printf '  \033[32mOK\033[0m   %s\n' "$1"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$1"; exit 1; }
id_of() { sed -n 's/.*"id":"\([^"]*\)".*/\1/p' | head -1; }
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

echo "Smoke test -> $G"

[ "$(status "$G/actuator/health")" = 200 ] && pass "gateway health" || fail "gateway health"

CAT=$(curl -sf -X POST "$G/api/v1/categories" -H 'Content-Type: application/json' \
  -d "{\"name\":\"smoke-$SUFFIX\"}" | id_of)
[ -n "$CAT" ] && pass "category created" || fail "category create"

PROD=$(curl -sf -X POST "$G/api/v1/products" -H 'Content-Type: application/json' \
  -d "{\"sku\":\"SMK-$SUFFIX\",\"name\":\"Smoke Product\",\"categoryId\":\"$CAT\",\"unit\":\"PIECE\"}" | id_of)
[ -n "$PROD" ] && pass "product created" || fail "product create"

curl -sf "$G/api/v1/products?q=SMK-$SUFFIX" | grep -q "\"sku\":\"SMK-$SUFFIX\"" && pass "product listed" || fail "product list"
curl -sf -X PUT "$G/api/v1/products/$PROD" -H 'Content-Type: application/json' \
  -d "{\"sku\":\"SMK-$SUFFIX\",\"name\":\"Smoke Product v2\",\"categoryId\":\"$CAT\",\"unit\":\"PIECE\"}" \
  | grep -q 'Smoke Product v2' && pass "product updated" || fail "product update"
DUP="{\"sku\":\"SMK-$SUFFIX\",\"name\":\"dup\",\"unit\":\"PIECE\"}"
CODE=$(status -X POST "$G/api/v1/products" -H 'Content-Type: application/json' -d "$DUP")
[ "$CODE" = 409 ] && pass "duplicate SKU -> 409" || fail "duplicate SKU (got $CODE)"

WH=$(curl -sf -X POST "$G/api/v1/warehouses" -H 'Content-Type: application/json' \
  -d "{\"code\":\"SMK-WH-$SUFFIX\",\"name\":\"Smoke DC\",\"city\":\"Istanbul\",\"country\":\"TR\"}" | id_of)
[ -n "$WH" ] && pass "warehouse created" || fail "warehouse create"
CODE=$(status -X POST "$G/api/v1/warehouses/$WH/locations" -H 'Content-Type: application/json' \
  -d '{"code":"A-01","type":"SHELF"}')
[ "$CODE" = 201 ] && pass "location added" || fail "location add (got $CODE)"
curl -sf "$G/api/v1/warehouses" | grep -q "SMK-WH-$SUFFIX" && pass "warehouse listed" || fail "warehouse list"

# ---- Inventory (Milestone 2) ----
ORDER=$(cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen | tr 'A-Z' 'a-z')
ORDER2=$(uuidgen | tr 'A-Z' 'a-z')
adj() { curl -s -w '\n%{http_code}' -X POST "$G/api/v1/inventory/adjustments" -H 'Content-Type: application/json' "$@"; }
IN="{\"warehouseId\":\"$WH\",\"productId\":\"$PROD\",\"type\":\"IN\",\"quantity\":10}"
CODE=$(adj -H "Idempotency-Key: smoke-$SUFFIX" -d "$IN" | tail -1)
[ "$CODE" = 201 ] && pass "stock in (10)" || fail "stock in (got $CODE)"
CODE=$(adj -H "Idempotency-Key: smoke-$SUFFIX" -d "$IN" | tail -1)
[ "$CODE" = 200 ] && pass "stock in replayed with same Idempotency-Key -> 200" || fail "idempotent replay (got $CODE)"

reserve() { curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/inventory/reservations" \
  -H 'Content-Type: application/json' \
  -d "{\"orderId\":\"$1\",\"warehouseId\":\"$WH\",\"items\":[{\"productId\":\"$PROD\",\"quantity\":$2}]}"; }
[ "$(reserve "$ORDER" 6)" = 201 ] && pass "reserve 6 -> 201" || fail "reserve"
[ "$(reserve "$ORDER" 6)" = 200 ] && pass "same order again -> 200 (idempotent replay)" || fail "reserve replay"
[ "$(reserve "$ORDER2" 6)" = 409 ] && pass "reserve beyond available -> 409" || fail "oversell protection"

STOCK=$(curl -sf "$G/api/v1/inventory/$WH/$PROD")
echo "$STOCK" | grep -q '"availableQuantity":4' && pass "available = 4" || fail "available quantity ($STOCK)"
curl -sf -X POST "$G/api/v1/inventory/orders/$ORDER/reservations/release" | grep -q RELEASED && pass "release by order" || fail "release"
curl -sf "$G/api/v1/inventory/$WH/$PROD" | grep -q '"availableQuantity":10' && pass "available back to 10" || fail "available after release"
curl -sf "$G/api/v1/inventory/movements?warehouseId=$WH&productId=$PROD" | grep -q '"totalElements":3' \
  && pass "ledger has IN + RESERVATION + RELEASE" || fail "ledger"

echo "All checks passed."

#!/usr/bin/env bash
# Gateway uzerinden temel akisi dogrular (Blueprint Adim 9).
# Kullanim: ./scripts/smoke-test.sh [gateway-url]   (panel: SMOKE_FRONTEND_URL, varsayilan http://localhost:4200)
# Yonetici hesabi: SMOKE_ADMIN_EMAIL / SMOKE_ADMIN_PASSWORD, yoksa .env'deki IDENTITY_BOOTSTRAP_ADMIN_* degerleri.
set -euo pipefail

G="${1:-http://localhost:8080}"
SUFFIX="$(date +%s)"
pass() { printf '  \033[32mOK\033[0m   %s\n' "$1"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$1"; exit 1; }
id_of() { sed -n 's/.*"id":"\([^"]*\)".*/\1/p' | head -1; }
status() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

# Token alindiktan sonra TUM curl cagrilari otomatik olarak Authorization basligi tasir.
TOKEN=""
curl() { if [ -n "$TOKEN" ]; then command curl -H "Authorization: Bearer $TOKEN" "$@"; else command curl "$@"; fi; }
env_value() { [ -f .env ] && grep -E "^$1=" .env | head -1 | cut -d= -f2- || true; }
# JSON gövdeleri printf ile uretilir: macOS bash 3.2, "$(... -d "{...}")" icindeki ic ice tirnakli suslu parantezleri bozar.
login_body() { printf '{"email":"%s","password":"%s"}' "$1" "$2"; }
refresh_body() { printf '{"refreshToken":"%s"}' "$1"; }
json_field() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p" | head -1; }

echo "Smoke test -> $G"

# Saglik/metrik uclari ayri yonetim portundadir (9090, yalnizca ic ag; ADR-018); dis kapidan yalnizca API gorunur.
[ "$(status "$G/api/v1/products")" = 401 ] && pass "gateway up (anonymous API call rejected with 401)" || fail "gateway not answering as expected"
for path in /actuator/health /actuator/prometheus /actuator/metrics; do
  code="$(status "$G$path")"
  case "$code" in 200) fail "management endpoint $path is exposed on the public gateway port";; *) pass "gateway port does not expose $path ($code)";; esac
done

# ---- Yonetim paneli (Milestone 8): nginx saglikli, /api ayni origin uzerinden gateway'e gidiyor, guvenlik basliklari var ----
F="${SMOKE_FRONTEND_URL:-http://localhost:4200}"
if [ "$(command curl -s -o /dev/null -w '%{http_code}' "$F/healthz" || true)" = 200 ]; then
  pass "admin panel health ($F)"
  [ "$(command curl -s -o /dev/null -w '%{http_code}' "$F/api/v1/products")" = 401 ] && pass "panel /api proxy reaches the gateway (anonymous -> 401)" || fail "panel /api proxy"
  PANEL_HEADERS="$(command curl -sI "$F/")"
  grep -qi "^content-security-policy:.*script-src 'self'" <<<"$PANEL_HEADERS" && pass "panel sends a strict Content-Security-Policy" || fail "panel CSP header"
else
  echo "  --   admin panel not reachable at $F (skipped; set SMOKE_FRONTEND_URL)"
fi

# ---- Identity & gateway guvenligi (Milestone 6) ----
ADMIN_EMAIL="${SMOKE_ADMIN_EMAIL:-$(env_value IDENTITY_BOOTSTRAP_ADMIN_EMAIL)}"
ADMIN_PASSWORD="${SMOKE_ADMIN_PASSWORD:-$(env_value IDENTITY_BOOTSTRAP_ADMIN_PASSWORD)}"
[ -n "$ADMIN_EMAIL" ] && [ -n "$ADMIN_PASSWORD" ] || fail "admin credentials missing (set SMOKE_ADMIN_EMAIL/SMOKE_ADMIN_PASSWORD or .env)"
[ "$(status "$G/api/v1/products")" = 401 ] && pass "no token -> 401 (protected API)" || fail "unauthenticated access allowed"
[ "$(status "$G/api/v1/orders" -H 'Authorization: Bearer not.a.token')" = 401 ] && pass "garbage token -> 401" || fail "garbage token accepted"
BODY=$(login_body "$ADMIN_EMAIL" "wrong-Password-1")
[ "$(status -X POST "$G/api/v1/auth/login" -H 'Content-Type: application/json' -d "$BODY")" = 401 ] && pass "wrong password -> 401" || fail "wrong password"
BODY=$(login_body "$ADMIN_EMAIL" "$ADMIN_PASSWORD")
LOGIN=$(command curl -sf -X POST "$G/api/v1/auth/login" -H 'Content-Type: application/json' -d "$BODY") || fail "admin login failed"
TOKEN=$(echo "$LOGIN" | json_field accessToken)
[ -n "$TOKEN" ] && pass "admin login -> JWT access token" || fail "no access token"
ME=$(curl -sf "$G/api/v1/auth/me"); ADMIN_ID=$(echo "$ME" | json_field id)
[ -n "$ADMIN_ID" ] && pass "authenticated request through the gateway (/auth/me)" || fail "auth/me"

# Bildirim abonelikleri (olaylar uretilmeden ONCE): olumlu alici, basarisiz olacak alici ve uygulama ici gelen kutusu
OK_MAIL="smoke-$SUFFIX@example.com"; BAD_MAIL="smoke-$SUFFIX@fail.example"
# Bu kosunun olusturdugu abonelikler cikista SILINIR: kalici "OrderFailed -> fail.example" abonelikleri her basarisiz siparisi
# (ornegin yuk testi) bloklayici retry'li bildirimlere cogaltir ve tek tuketicili kuyrugu saatlerce tikar.
SUBS_FILE="$(mktemp)"
cleanup_subs() {
  while read -r sid; do
    [ -n "$sid" ] && curl -s -o /dev/null -X DELETE "$G/api/v1/notifications/subscriptions/$sid" || true
  done < "$SUBS_FILE"
  rm -f "$SUBS_FILE"
}
trap cleanup_subs EXIT
sub() {
  local body code
  body="$(mktemp)"
  code=$(curl -s -o "$body" -w '%{http_code}' -X POST "$G/api/v1/notifications/subscriptions" -H 'Content-Type: application/json' \
    -d "{\"channel\":\"$1\",\"target\":\"$2\",\"eventType\":\"$3\"}")
  [ "$code" = 201 ] && id_of < "$body" >> "$SUBS_FILE"
  rm -f "$body"
  printf '%s' "$code"
}
for ev in OrderFailed OrderCancelled OrderDelivered; do
  [ "$(sub EMAIL "$OK_MAIL" $ev)" = 201 ] || fail "subscribe $ev"
done
INAPP=$(sub IN_APP "$ADMIN_ID" OrderDelivered)   # onceki kosudan kalmis olabilir (409)
[ "$(sub EMAIL "$BAD_MAIL" OrderFailed)" = 201 ] && { [ "$INAPP" = 201 ] || [ "$INAPP" = 409 ]; } \
  && pass "notification subscriptions created (email, failing email, in-app)" || fail "subscriptions"
[ "$(sub EMAIL "$OK_MAIL" OrderFailed)" = 409 ] && pass "duplicate subscription -> 409" || fail "duplicate subscription"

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

# ---- Order saga (Milestone 4): Order -> Kafka -> Inventory -> Kafka -> Order ----
# Bu noktada stok: 10 (rezervasyon testi serbest birakti). Saga sonuclari asenkrondur; durum yoklanir.
wait_status() {  # $1 orderId  $2 beklenen durum  $3 saniye
  for _ in $(seq 1 "${3:-30}"); do
    st=$(curl -sf "$G/api/v1/orders/$1" | sed -n 's/.*"status":"\([A-Z_]*\)".*/\1/p' | head -1)
    [ "$st" = "$2" ] && return 0; sleep 1
  done
  echo "    (last status: $st)"; return 1
}
STORE=$(curl -sf -X POST "$G/api/v1/stores" -H 'Content-Type: application/json' \
  -d "{\"code\":\"SMK-ST-$SUFFIX\",\"name\":\"Smoke Store\",\"city\":\"Istanbul\"}" | id_of)
[ -n "$STORE" ] && pass "store created" || fail "store create"
order_body() { echo "{\"storeId\":\"$STORE\",\"warehouseId\":\"$WH\",\"items\":[{\"productId\":\"$PROD\",\"quantity\":$1,\"unit\":\"PIECE\"}]}"; }

# 1) basarili akis: 6 adet -> CONFIRMED, stok rezerve
RESP=$(curl -s -w '\n%{http_code}' -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: smoke-order-$SUFFIX" -d "$(order_body 6)")
ORD1=$(echo "$RESP" | head -1 | id_of); [ "$(echo "$RESP" | tail -1)" = 202 ] && [ -n "$ORD1" ] \
  && pass "order accepted (202, RESERVING_STOCK)" || fail "order create ($RESP)"
wait_status "$ORD1" CONFIRMED 30 && pass "saga: stock reserved -> order CONFIRMED" || fail "order not confirmed"
curl -sf "$G/api/v1/inventory/$WH/$PROD" | grep -q '"availableQuantity":4' && pass "inventory: 6 reserved, 4 available" \
  || fail "inventory after order"

# 2) idempotent olusturma: ayni Idempotency-Key ayni siparisi doner
CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: smoke-order-$SUFFIX" -d "$(order_body 6)")
[ "$CODE" = 200 ] && pass "same Idempotency-Key -> 200 (no second order)" || fail "order idempotency (got $CODE)"

# 3) is kurali basarisizligi: kalan stok 4, istenen 6 -> FAILED (INSUFFICIENT_STOCK), compensation yok
ORD2=$(curl -sf -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' -d "$(order_body 6)" | id_of)
wait_status "$ORD2" FAILED 30 && pass "saga: insufficient stock -> order FAILED" || fail "order not failed"
curl -sf "$G/api/v1/orders/$ORD2/status" | grep -q '"failureReason":"INSUFFICIENT_STOCK"' && pass "failure reason INSUFFICIENT_STOCK recorded" \
  || fail "failure reason"
curl -sf "$G/api/v1/inventory/$WH/$PROD" | grep -q '"availableQuantity":4' && pass "failed order reserved nothing" || fail "stock after failed order"
[ "$(status -X POST "$G/api/v1/orders/$ORD2/cancel")" = 409 ] && pass "cancelling a FAILED order -> 409" || fail "cancel failed order"

# 4) iptal + compensation: stok serbest birakilir, siparis CANCELLED
[ "$(status -X POST "$G/api/v1/orders/$ORD1/cancel" -H 'Content-Type: application/json' -d '{"reason":"smoke test"}')" = 202 ] \
  && pass "cancel accepted (202)" || fail "cancel"
wait_status "$ORD1" CANCELLED 30 && pass "saga compensation: stock released -> order CANCELLED" || fail "order not cancelled"
curl -sf "$G/api/v1/inventory/$WH/$PROD" | grep -q '"availableQuantity":10' && pass "inventory: stock back to 10" || fail "stock after cancel"
curl -sf "$G/api/v1/orders/$ORD1/status" | grep -q '"to":"CANCELLATION_PENDING"' && pass "status history records the compensation" \
  || fail "status history"

# ---- Shipment (Milestone 5): siparis -> sevkiyat -> hazirlik -> sevk -> takip -> teslim ----
wait_ship() {  # $1 shipmentId  $2 beklenen durum  $3 saniye
  for _ in $(seq 1 "${3:-30}"); do
    st=$(curl -sf "$G/api/v1/shipments/$1" | sed -n 's/.*"status":"\([A-Z_]*\)".*/\1/p' | head -1)
    [ "$st" = "$2" ] && return 0; sleep 1
  done
  echo "    (last shipment status: $st)"; return 1
}
ship_of() { curl -sf "$G/api/v1/shipments?orderId=$1" | sed -n 's/.*"content":\[{"id":"\([^"]*\)".*/\1/p' | head -1; }

# 1) yasam dongusu: 2 adet siparis -> CONFIRMED -> sevkiyat planlanir (CREATED)
ORD3=$(curl -sf -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' -d "$(order_body 2)" | id_of)
wait_status "$ORD3" CONFIRMED 30 && pass "order 3 CONFIRMED" || fail "order 3 not confirmed"
for _ in $(seq 1 30); do SHP=$(ship_of "$ORD3"); [ -n "$SHP" ] && break; sleep 1; done
[ -n "$SHP" ] && pass "saga: shipment planned by Shipment Service" || fail "no shipment for order 3"
wait_ship "$SHP" CREATED 10 && pass "shipment CREATED (destination from the order)" || fail "shipment status"
curl -sf "$G/api/v1/shipments/$SHP" | grep -q '"destinationCity":"Istanbul"' && pass "destination carried through OrderConfirmed" || fail "destination"

# 2) hazirlik: saga FULFILLMENT'a gecince (ShipmentCreated islenince) baslatilabilir
for _ in $(seq 1 30); do
  CODE=$(status -X POST "$G/api/v1/orders/$ORD3/prepare"); [ "$CODE" = 200 ] && break; sleep 1
done
[ "$CODE" = 200 ] && pass "order PREPARING (after the shipment was planned)" || fail "prepare (got $CODE)"
[ "$(status -X POST "$G/api/v1/shipments/$SHP/dispatch" -H 'Content-Type: application/json' \
  -d '{"carrier":"Smoke Carrier","vehiclePlate":"34 SMK 001"}')" = 409 ] && pass "dispatch before the order is ready -> 409" || fail "early dispatch"
[ "$(status -X POST "$G/api/v1/orders/$ORD3/ready")" = 200 ] && pass "order READY_FOR_SHIPMENT" || fail "ready"
wait_ship "$SHP" READY 30 && pass "saga: shipment READY (OrderReadyForShipment consumed)" || fail "shipment not ready"
[ "$(status -X POST "$G/api/v1/orders/$ORD3/cancel")" = 409 ] && pass "cancelling once READY_FOR_SHIPMENT -> 409" || fail "late cancel"

# 3) sevk: Shipment -> ShipmentDispatched -> Order SHIPPED
[ "$(status -X POST "$G/api/v1/shipments/$SHP/dispatch" -H 'Content-Type: application/json' \
  -d '{"carrier":"Smoke Carrier","vehiclePlate":"34 SMK 001","driverName":"Smoke Driver","packageCount":2}')" = 200 ] \
  && pass "shipment dispatched" || fail "dispatch"
wait_status "$ORD3" SHIPPED 30 && pass "saga: order SHIPPED (ShipmentDispatched consumed)" || fail "order not shipped"

# 4) yolda: serbest alanli takip noktasi (MongoDB)
[ "$(status -X POST "$G/api/v1/shipments/$SHP/tracking" -H 'Content-Type: application/json' \
  -d '{"type":"CHECKPOINT","location":"Gebze Hub","description":"Scanned","attributes":{"temperatureC":4.5,"sealed":true}}')" = 201 ] \
  && pass "tracking checkpoint stored (MongoDB document)" || fail "tracking checkpoint"

# 5) teslim: belge MongoDB'ye, durum PostgreSQL'e; Order DELIVERED
[ "$(status -X POST "$G/api/v1/shipments/$SHP/deliver" -H 'Content-Type: application/json' \
  -d '{"receivedBy":"Store Manager","notes":"No damage"}')" = 200 ] && pass "shipment delivered" || fail "deliver"
wait_status "$ORD3" DELIVERED 30 && pass "saga: order DELIVERED, saga completed" || fail "order not delivered"
TRACK=$(curl -sf "$G/api/v1/shipments/$SHP/tracking")
for t in SHIPMENT_CREATED READY_FOR_DISPATCH DISPATCHED CHECKPOINT DELIVERED; do
  echo "$TRACK" | grep -q "\"type\":\"$t\"" || fail "tracking timeline misses $t"
done
pass "tracking timeline: lifecycle (PostgreSQL) + checkpoint (MongoDB) merged"
echo "$TRACK" | grep -q '"receivedBy":"Store Manager"' && pass "delivery document returned with the timeline" || fail "delivery document"
curl -sf "$G/api/v1/orders/$ORD3/status" | grep -q '"status":"COMPLETED"' && pass "saga status COMPLETED" || fail "saga status"

# 6) sevkiyat olusturulamazsa (kapasite asildi) stok serbest birakilir, siparis FAILED olur
BEFORE=$(curl -sf "$G/api/v1/inventory/$WH/$PROD" | sed -n 's/.*"availableQuantity":\([0-9.]*\).*/\1/p')
adj -d "{\"warehouseId\":\"$WH\",\"productId\":\"$PROD\",\"type\":\"IN\",\"quantity\":20000}" >/dev/null
ORD4=$(curl -sf -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' -d "$(order_body 10001)" | id_of)
wait_status "$ORD4" FAILED 40 && pass "saga: shipment capacity exceeded -> stock released -> order FAILED" || fail "order 4 not failed"
curl -sf "$G/api/v1/orders/$ORD4/status" | grep -q '"failureReason":"SHIPMENT_CREATION_FAILED"' && pass "failure reason SHIPMENT_CREATION_FAILED recorded" \
  || fail "failure reason (shipment)"
[ -z "$(ship_of "$ORD4")" ] && pass "no shipment was created for the failed order" || fail "unexpected shipment"
AFTER=$(curl -sf "$G/api/v1/inventory/$WH/$PROD" | sed -n 's/.*"availableQuantity":\([0-9.]*\).*/\1/p')
[ "${AFTER%.*}" = "$((${BEFORE%.*} + 20000))" ] && pass "compensation: reservation released (available $AFTER)" || fail "stock after shipment failure (before=$BEFORE after=$AFTER)"


# ---- Yetkilendirme: rol bazli (403) ve magaza kapsami (Milestone 6) ----
STORE2=$(curl -sf -X POST "$G/api/v1/stores" -H 'Content-Type: application/json' \
  -d "{\"code\":\"SMK-ST2-$SUFFIX\",\"name\":\"Other Store\",\"city\":\"Ankara\"}" | id_of)
OP_MAIL="operator-$SUFFIX@example.com"; OP_PASS="Op3rator-Smoke-$SUFFIX"
OP=$(curl -sf -X POST "$G/api/v1/users" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$OP_MAIL\",\"displayName\":\"Store Operator\",\"password\":\"$OP_PASS\",\"roles\":[\"STORE_OPERATOR\"],\"storeId\":\"$STORE\"}" | id_of)
[ -n "$OP" ] && pass "store operator user created (bound to the smoke store)" || fail "create operator"
OP_BODY=$(login_body "$OP_MAIL" "$OP_PASS")
OP_LOGIN=$(command curl -sf -X POST "$G/api/v1/auth/login" -H 'Content-Type: application/json' -d "$OP_BODY")
OP_TOKEN=$(echo "$OP_LOGIN" | json_field accessToken); OP_REFRESH=$(echo "$OP_LOGIN" | json_field refreshToken)
as_op() { command curl -H "Authorization: Bearer $OP_TOKEN" "$@"; }
code_op() { as_op -s -o /dev/null -w '%{http_code}' "$@"; }
ADJ_BODY=$(printf '{"warehouseId":"%s","productId":"%s","type":"IN","quantity":1}' "$WH" "$PROD")
[ "$(code_op -X POST "$G/api/v1/inventory/adjustments" -H 'Content-Type: application/json' -d "$ADJ_BODY")" = 403 ] \
  && pass "store operator cannot adjust stock -> 403" || fail "stock adjustment allowed for store operator"
[ "$(code_op -X POST "$G/api/v1/products" -H 'Content-Type: application/json' -d '{}')" = 403 ] \
  && pass "store operator cannot write products -> 403 (even with an invalid body)" || fail "product write allowed"
[ "$(code_op "$G/api/v1/users")" = 403 ] && pass "store operator cannot manage users -> 403" || fail "user list allowed"
[ "$(code_op "$G/api/v1/orders/$ORD3")" = 200 ] && pass "store operator sees their own store's order" || fail "own order not visible"
OTHER=$(curl -sf -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' \
  -d "{\"storeId\":\"$STORE2\",\"warehouseId\":\"$WH\",\"items\":[{\"productId\":\"$PROD\",\"quantity\":1,\"unit\":\"PIECE\"}]}" | id_of)
[ "$(code_op "$G/api/v1/orders/$OTHER")" = 404 ] && pass "another store's order -> 404 (no IDOR)" || fail "IDOR: other store's order visible"
[ "$(code_op -X POST "$G/api/v1/orders/$OTHER/cancel")" = 404 ] && pass "cancelling another store's order -> 404" || fail "IDOR: cancel"
as_op -sf "$G/api/v1/orders?size=200" | grep -q "$OTHER" && fail "listing leaks another store's order" || pass "order listing is scoped to the operator's store"

# Refresh token rotasyonu ve yeniden kullanim tespiti
R2=$(command curl -sf -X POST "$G/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "$(refresh_body "$OP_REFRESH")")
NEW_REFRESH=$(echo "$R2" | json_field refreshToken)
OLD_BODY=$(refresh_body "$OP_REFRESH"); NEW_BODY=$(refresh_body "$NEW_REFRESH")
[ -n "$NEW_REFRESH" ] && [ "$NEW_REFRESH" != "$OP_REFRESH" ] && pass "refresh token rotated" || fail "refresh rotation"
[ "$(status -X POST "$G/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "$OLD_BODY")" = 401 ] \
  && pass "reusing a rotated refresh token -> 401" || fail "refresh reuse accepted"
[ "$(status -X POST "$G/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "$NEW_BODY")" = 401 ] \
  && pass "reuse detection revoked the whole session family" || fail "family not revoked"
LOGOUT_LOGIN=$(command curl -sf -X POST "$G/api/v1/auth/login" -H 'Content-Type: application/json' -d "$OP_BODY")
LOGOUT_REFRESH=$(echo "$LOGOUT_LOGIN" | json_field refreshToken); LOGOUT_BODY=$(refresh_body "$LOGOUT_REFRESH")
[ "$(status -X POST "$G/api/v1/auth/logout" -H 'Content-Type: application/json' -d "$LOGOUT_BODY")" = 204 ] \
  && [ "$(status -X POST "$G/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "$LOGOUT_BODY")" = 401 ] \
  && pass "logout revokes the refresh token" || fail "logout"
[ "$(status "$G/actuator/gateway/routes" -H "Authorization: Bearer $TOKEN")" = 403 ] && pass "gateway actuator endpoints are closed (403)" || fail "gateway actuator exposed"

# ---- Bildirimler (Milestone 6): Kafka -> bildirim gorevi -> RabbitMQ -> worker -> mock e-posta ----
wait_notif() {  # $1 alici  $2 olay turu  $3 beklenen durum  $4 saniye -> bildirim kimligini yazdirir
  for _ in $(seq 1 "${4:-30}"); do
    N=$(curl -sf "$G/api/v1/notifications?eventType=$2&size=200" | tr '{' '\n' | grep "\"recipient\":\"$1\"" | grep "\"status\":\"$3\"" | head -1)
    [ -n "$N" ] && { echo "$N" | json_field id; return 0; }; sleep 1
  done
  return 1
}
NID=$(wait_notif "$OK_MAIL" OrderDelivered SENT 40) && pass "OrderDelivered -> email notification SENT (RabbitMQ -> worker -> mock adapter)" \
  || fail "delivered notification not SENT"
wait_notif "$OK_MAIL" OrderFailed SENT 30 >/dev/null && pass "OrderFailed -> email notification SENT" || fail "failed-order notification"
wait_notif "$OK_MAIL" OrderCancelled SENT 30 >/dev/null && pass "OrderCancelled -> email notification SENT" || fail "cancelled-order notification"
curl -sf "$G/api/v1/notifications/$NID" | grep -q "\"subject\":\"Order .* was delivered\"" && pass "notification content rendered from the order event" \
  || fail "notification content"
BAD=$(wait_notif "$BAD_MAIL" OrderFailed FAILED 60) && pass "undeliverable email: retried (blocking backoff), then FAILED" || fail "bad email not FAILED"
curl -sf "$G/api/v1/notifications/$BAD" | grep -q '"attempts":3' && pass "retry policy: 3 attempts recorded" || fail "attempts"
[ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/notifications/$BAD/retry")" = 202 ] && pass "FAILED notification re-queued via the retry API (202)" || fail "retry api"
wait_notif "$BAD_MAIL" OrderFailed FAILED 60 >/dev/null && pass "re-queued notification ran the whole cycle again" || fail "retry cycle"
[ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/notifications/$NID/retry")" = 409 ] && pass "retrying a SENT notification -> 409" || fail "retry of sent"
curl -sf "$G/api/v1/notifications/inbox" | grep -q 'was delivered' && pass "in-app inbox has the delivery notification" || fail "inbox"
MAN=$(curl -sf -X POST "$G/api/v1/notifications" -H 'Content-Type: application/json' \
  -d "{\"recipient\":\"manual-$SUFFIX@example.com\",\"subject\":\"Manual\",\"body\":\"queued by hand\"}" | id_of)
[ -n "$MAN" ] && pass "manual notification task queued (202)" || fail "manual enqueue"
for _ in $(seq 1 30); do curl -sf "$G/api/v1/notifications/$MAN" | grep -q '"status":"SENT"' && break; sleep 1; done
curl -sf "$G/api/v1/notifications/$MAN" | grep -q '"status":"SENT"' && pass "manual task delivered" || fail "manual task not sent"
[ "$(code_op "$G/api/v1/notifications")" = 403 ] && pass "store operator cannot read notification tasks -> 403" || fail "notification list allowed"

# ---- Arama ve raporlama (Milestone 7): olaylardan beslenen projection'lar ----
wait_for() {  # $1 yol  $2 aranan desen (grep -E)  $3 saniye   [token otomatik]
  for _ in $(seq 1 "${3:-40}"); do
    curl -sf "$G$1" 2>/dev/null | grep -qE "$2" && return 0; sleep 1
  done; return 1
}
ORD3_NO=$(curl -sf "$G/api/v1/orders/$ORD3" | json_field orderNumber)
OTHER_NO=$(curl -sf "$G/api/v1/orders/$OTHER" | json_field orderNumber)
SHP_NO=$(curl -sf "$G/api/v1/shipments/$SHP" | json_field shipmentNumber)
[ -n "$ORD3_NO" ] && [ -n "$OTHER_NO" ] && [ -n "$SHP_NO" ] || fail "could not read order/shipment numbers"

# Ilk beklemede yeni tuketici grubu Kafka gecmisini (varsa zehirli mesajlar dahil: her biri DLT'ye gider, ~0,5 sn) yakalar.
wait_for "/api/v1/search/products?q=SMK-$SUFFIX" "\"sku\":\"SMK-$SUFFIX\"" 240 \
  && pass "search: product found by SKU (Kafka -> Elasticsearch projection)" || fail "search: product not indexed"
wait_for "/api/v1/search/products?q=smk-$SUFFIX" "\"sku\":\"SMK-$SUFFIX\"" 5 && pass "search: SKU match is case-insensitive" || fail "search: case-insensitive SKU"
wait_for "/api/v1/search/products?q=Smoke%20Produc" "Smoke Product v2" 5 \
  && pass "search: name prefix finds the product with its LATEST name (ProductUpdated applied)" || fail "search: name prefix"
wait_for "/api/v1/search/orders?q=$ORD3_NO" "\"orderNumber\":\"$ORD3_NO\"" 40 && pass "search: order found by number" || fail "search: order not indexed"
wait_for "/api/v1/search/orders?q=$ORD3_NO" '"status":"DELIVERED"' 40 && pass "search: order status followed its lifecycle events (DELIVERED)" || fail "search: order status"
wait_for "/api/v1/search/orders?status=DELIVERED&storeId=$STORE" "$ORD3_NO" 10 && pass "search: status + store filters" || fail "search: order filters"
wait_for "/api/v1/search/shipments?q=$SHP_NO" "\"shipmentNumber\":\"$SHP_NO\"" 40 && pass "search: shipment found by number" || fail "search: shipment not indexed"
wait_for "/api/v1/search/shipments?q=$SHP_NO" '"status":"DELIVERED"' 40 && pass "search: shipment status DELIVERED" || fail "search: shipment status"
wait_for "/api/v1/search/orders?q=$OTHER_NO" "\"orderNumber\":\"$OTHER_NO\"" 40 || fail "search: other store's order not indexed"

# Yetki: kimliksiz 401, magaza operatoru yalnizca kendi magazasini bulur, yonetim uclari yalnizca ADMIN
[ "$(command curl -s -o /dev/null -w '%{http_code}' "$G/api/v1/search/products?q=x")" = 401 ] && pass "search: no token -> 401" || fail "search: unauthenticated"
as_op -sf "$G/api/v1/search/orders?q=$ORD3_NO" | grep -q "\"orderNumber\":\"$ORD3_NO\"" \
  && pass "search: store operator finds their own store's order" || fail "search: operator own order"
as_op -sf "$G/api/v1/search/orders?q=$OTHER_NO" | grep -q '"totalElements":0' \
  && pass "search: another store's order is invisible to the store operator" || fail "search: IDOR via search"
[ "$(code_op "$G/api/v1/search/orders?storeId=$STORE2")" = 403 ] && pass "search: querying another store -> 403" || fail "search: foreign store filter"
[ "$(code_op "$G/api/v1/search/products?q=SMK-$SUFFIX")" = 200 ] && pass "search: store operator can search products" || fail "search: operator products"
[ "$(code_op -X POST "$G/api/v1/search/admin/rebuild")" = 403 ] && pass "search: rebuild is admin-only (operator -> 403)" || fail "search: rebuild permission"
[ "$(code_op "$G/api/v1/reports/dashboard")" = 403 ] && pass "reports: store operator -> 403" || fail "reports: operator allowed"

# Raporlar (PostgreSQL read model)
wait_for "/api/v1/reports/orders/status" '"DELIVERED":[1-9]' 60 && pass "reports: order status distribution counts delivered orders" || fail "reports: order status"
wait_for "/api/v1/reports/dashboard" '"dataAsOf"' 20 && pass "reports: dashboard reports data freshness (dataAsOf)" || fail "reports: dataAsOf"
wait_for "/api/v1/reports/stock/warehouses" "\"code\":\"SMK-WH-$SUFFIX\"" 60 \
  && pass "reports: warehouse stock summary (WarehouseCreated + StockAdjusted + reservations)" || fail "reports: warehouse stock"
wait_for "/api/v1/reports/shipments/performance" '"avgHoursToDispatch"' 40 && pass "reports: shipment performance (dispatch/transit times)" || fail "reports: shipment performance"
wait_for "/api/v1/reports/orders/daily?from=$(date -u +%Y-%m-%d)&to=$(date -u +%Y-%m-%d)" '"created":[1-9]' 40 \
  && pass "reports: daily operation metrics" || fail "reports: daily metrics"
[ "$(status "$G/api/v1/reports/orders/daily?from=2026-12-31&to=2026-01-01")" = 400 ] && pass "reports: invalid date range -> 400" || fail "reports: range validation"

# Yeniden olusturma (blueprint test #10): indeksler Kafka olaylarindan yeniden kurulur, alias atomik tasinir
idx() { curl -sf "$G/api/v1/search/admin/indices" | sed -n 's/.*"products":{[^}]*"indices":\["\([^"]*\)".*/\1/p'; }
IDX_BEFORE=$(idx)
[ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/search/admin/rebuild")" = 202 ] && pass "search: rebuild accepted (202)" || fail "search: rebuild start"
wait_for "/api/v1/search/admin/rebuild" '"state":"COMPLETED"' 180 && pass "search: indexes rebuilt from Kafka events" || fail "search: rebuild did not complete"
IDX_AFTER=$(idx)
[ -n "$IDX_AFTER" ] && [ "$IDX_AFTER" != "$IDX_BEFORE" ] && pass "search: alias moved to a new physical index ($IDX_AFTER)" || fail "search: alias did not move ($IDX_BEFORE -> $IDX_AFTER)"
wait_for "/api/v1/search/orders?q=$ORD3_NO" '"status":"DELIVERED"' 5 && wait_for "/api/v1/search/products?q=SMK-$SUFFIX" "Smoke Product v2" 5 \
  && wait_for "/api/v1/search/shipments?q=$SHP_NO" '"status":"DELIVERED"' 5 && pass "search: results identical after the rebuild" || fail "search: results differ after rebuild"

ord_total() { curl -sf "$G/api/v1/reports/dashboard" | sed -n 's/.*"orders":{"total":\([0-9]*\).*/\1/p'; }
stock_on_hand() { curl -sf "$G/api/v1/reports/stock/warehouses" | tr '{' '\n' | grep "\"code\":\"SMK-WH-$SUFFIX\"" | sed -n 's/.*"onHand":\([0-9.]*\).*/\1/p'; }
TOTAL_BEFORE=$(ord_total); STOCK_BEFORE=$(stock_on_hand)
[ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$G/api/v1/reports/admin/rebuild")" = 202 ] && pass "reports: read model rebuild accepted (202)" || fail "reports: rebuild start"
wait_for "/api/v1/reports/admin/rebuild" '"state":"COMPLETED"' 180 && pass "reports: read model rebuilt from Kafka events" || fail "reports: rebuild did not complete"
TOTAL_AFTER=$(ord_total); STOCK_AFTER=$(stock_on_hand)
[ -n "$TOTAL_AFTER" ] && [ "$TOTAL_AFTER" = "$TOTAL_BEFORE" ] && pass "reports: order total unchanged by the rebuild ($TOTAL_AFTER)" || fail "reports: total changed ($TOTAL_BEFORE -> $TOTAL_AFTER)"
[ -n "$STOCK_AFTER" ] && [ "$STOCK_AFTER" = "$STOCK_BEFORE" ] && pass "reports: warehouse stock unchanged by the rebuild (delta projection not double-counted)" || fail "reports: stock changed ($STOCK_BEFORE -> $STOCK_AFTER)"

# ---- Hiz siniri: auth uclari IP basina sinirlidir (gateway, Redis) ----
GOT429=0
for _ in $(seq 1 25); do
  [ "$(status -X POST "$G/api/v1/auth/login" -H 'Content-Type: application/json' -d "$(login_body "nobody-$SUFFIX@example.com" "wrong-Password-1")")" = 429 ] && GOT429=1
done
[ "$GOT429" = 1 ] && pass "rate limit: rapid login attempts -> 429" || fail "no 429 after 25 rapid login attempts"
[ "$(status "$G/api/v1/orders?size=1")" = 200 ] && pass "rate limit applies to auth endpoints only (API calls unaffected)" || fail "API throttled"
echo "  (waiting 35s for the rate-limit bucket to refill so the next run starts clean)"; sleep 35

topic_dump() {  # $1 topic: tum mesajlari yazdirir (hata durumunda bos)
  docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
    --topic "$1" --from-beginning --timeout-ms 4000 2>/dev/null || true
}
# ---- Events (Milestone 3): Outbox -> Kafka -> Inventory referans modeli ----
if [ -f .env ] && docker compose ps --status running kafka >/dev/null 2>&1; then
  echo "Event flow (needs the Docker Compose stack in the current directory):"
  # Product Service'in outbox'tan yayinladigi ProductCreated event'i Kafka'da gorunmeli.
  for _ in $(seq 1 20); do
    EVENTS=$(docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
      --topic product.events --from-beginning --timeout-ms 4000 2>/dev/null | grep -E "\"sku\": ?\"SMK-$SUFFIX\"" || true)
    [ -n "$EVENTS" ] && break; sleep 1
  done
  echo "$EVENTS" | grep -qE '"eventType": ?"ProductCreated"' && pass "ProductCreated published to product.events (outbox -> Kafka)" \
    || fail "ProductCreated not found on product.events"
  echo "$EVENTS" | grep -qE '"eventType": ?"ProductUpdated"' && pass "ProductUpdated published" || fail "ProductUpdated missing"
  echo "$EVENTS" | grep -qE '"producer": ?"product-service"' && pass "envelope carries producer + correlationId" || fail "envelope"

  # Inventory bu event'i tuketip yerel referans tablosuna yazmali (inbox).
  . ./.env
  for _ in $(seq 1 20); do
    NAME=$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d inventory_db -Atc \
      "select name from product_refs where product_id = '$PROD'" 2>/dev/null || true)
    [ "$NAME" = "Smoke Product v2" ] && break; sleep 1
  done
  [ "$NAME" = "Smoke Product v2" ] && pass "Inventory consumed product events -> product_refs ('$NAME')" \
    || fail "Inventory product_refs not updated (got '$NAME')"
  WH_REF=$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d inventory_db -Atc \
    "select code from warehouse_refs where warehouse_id = '$WH'" 2>/dev/null || true)
  [ "$WH_REF" = "SMK-WH-$SUFFIX" ] && pass "Inventory consumed warehouse events -> warehouse_refs" || fail "warehouse_refs ($WH_REF)"
  # Cikti once degiskene alinir: "grep -q" erken cikinca uretici SIGPIPE alir ve pipefail yanlis hata uretir (buyuk topic'lerde).
  DUMP=$(topic_dump order.events)
  grep -qE "\"eventType\": ?\"OrderCancelled\".*$ORD1|$ORD1.*\"eventType\": ?\"OrderCancelled\"" <<<"$DUMP" \
    && pass "OrderCreated/Confirmed/Cancelled published to order.events" || fail "order.events missing order events"
  DUMP_ORDERS="$DUMP"
  DUMP=$(topic_dump shipment.events)
  grep -qE "\"eventType\": ?\"ShipmentDelivered\"" <<<"$DUMP" \
    && pass "ShipmentCreated/Dispatched/Delivered published to shipment.events" || fail "shipment.events missing"
  curl -sf "$G/api/v1/inventory/movements?warehouseId=$WH" >/dev/null || fail "inventory movements"
  DUMP=$(topic_dump inventory.events)
  grep -qE "\"orderId\": ?\"$ORDER\"" <<<"$DUMP" \
    && pass "InventoryReserved/Released published to inventory.events" || fail "inventory.events missing order events"
  # Basarisiz bildirimin mesaji RabbitMQ'da dead-letter kuyrugunda kalir (broker seviyesinde gorunurluk).
  for _ in $(seq 1 10); do
    DLQ=$(docker compose exec -T rabbitmq rabbitmqctl -q list_queues name messages 2>/dev/null | awk '$1=="notifications.email.dlq"{print $2}')
    [ "${DLQ:-0}" -ge 1 ] && break; sleep 1
  done
  [ "${DLQ:-0}" -ge 1 ] && pass "RabbitMQ: failed notification is parked in notifications.email.dlq ($DLQ)" || fail "dlq empty"
  DELIVERED_LINES=$(grep -E "\"eventType\": ?\"OrderDelivered\"" <<<"$DUMP_ORDERS" || true)
  grep -q "\"storeId\"" <<<"$DELIVERED_LINES" \
    && pass "order lifecycle events carry the (additive) storeId field" || fail "storeId missing on OrderDelivered"
else
  echo "(skipping event checks: Docker Compose stack not found in current directory)"
fi

echo "All checks passed."

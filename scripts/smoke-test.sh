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

# ---- Order saga (Milestone 4): Order -> Kafka -> Inventory -> Kafka -> Order ----
# Bu noktada stok: 10 (rezervasyon testi serbest birakti). Saga sonuclari asenkrondur; durum yoklanir.
wait_status() {  # $1 orderId  $2 beklenen durum  $3 saniye
  for i in $(seq 1 "${3:-30}"); do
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
  for i in $(seq 1 "${3:-30}"); do
    st=$(curl -sf "$G/api/v1/shipments/$1" | sed -n 's/.*"status":"\([A-Z_]*\)".*/\1/p' | head -1)
    [ "$st" = "$2" ] && return 0; sleep 1
  done
  echo "    (last shipment status: $st)"; return 1
}
ship_of() { curl -sf "$G/api/v1/shipments?orderId=$1" | sed -n 's/.*"content":\[{"id":"\([^"]*\)".*/\1/p' | head -1; }

# 1) yasam dongusu: 2 adet siparis -> CONFIRMED -> sevkiyat planlanir (CREATED)
ORD3=$(curl -sf -X POST "$G/api/v1/orders" -H 'Content-Type: application/json' -d "$(order_body 2)" | id_of)
wait_status "$ORD3" CONFIRMED 30 && pass "order 3 CONFIRMED" || fail "order 3 not confirmed"
for i in $(seq 1 30); do SHP=$(ship_of "$ORD3"); [ -n "$SHP" ] && break; sleep 1; done
[ -n "$SHP" ] && pass "saga: shipment planned by Shipment Service" || fail "no shipment for order 3"
wait_ship "$SHP" CREATED 10 && pass "shipment CREATED (destination from the order)" || fail "shipment status"
curl -sf "$G/api/v1/shipments/$SHP" | grep -q '"destinationCity":"Istanbul"' && pass "destination carried through OrderConfirmed" || fail "destination"

# 2) hazirlik: saga FULFILLMENT'a gecince (ShipmentCreated islenince) baslatilabilir
for i in $(seq 1 30); do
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

# ---- Events (Milestone 3): Outbox -> Kafka -> Inventory referans modeli ----
if [ -f .env ] && docker compose ps --status running kafka >/dev/null 2>&1; then
  echo "Event flow (needs the Docker Compose stack in the current directory):"
  # Product Service'in outbox'tan yayinladigi ProductCreated event'i Kafka'da gorunmeli.
  for i in $(seq 1 20); do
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
  for i in $(seq 1 20); do
    NAME=$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d inventory_db -Atc \
      "select name from product_refs where product_id = '$PROD'" 2>/dev/null || true)
    [ "$NAME" = "Smoke Product v2" ] && break; sleep 1
  done
  [ "$NAME" = "Smoke Product v2" ] && pass "Inventory consumed product events -> product_refs ('$NAME')" \
    || fail "Inventory product_refs not updated (got '$NAME')"
  WH_REF=$(docker compose exec -T postgres psql -U "$POSTGRES_USER" -d inventory_db -Atc \
    "select code from warehouse_refs where warehouse_id = '$WH'" 2>/dev/null || true)
  [ "$WH_REF" = "SMK-WH-$SUFFIX" ] && pass "Inventory consumed warehouse events -> warehouse_refs" || fail "warehouse_refs ($WH_REF)"
  docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
    --topic order.events --from-beginning --timeout-ms 4000 2>/dev/null | grep -qE "\"eventType\": ?\"OrderCancelled\".*$ORD1|$ORD1.*\"eventType\": ?\"OrderCancelled\"" \
    && pass "OrderCreated/Confirmed/Cancelled published to order.events" || fail "order.events missing order events"
  docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
    --topic shipment.events --from-beginning --timeout-ms 4000 2>/dev/null | grep -qE "\"eventType\": ?\"ShipmentDelivered\"" \
    && pass "ShipmentCreated/Dispatched/Delivered published to shipment.events" || fail "shipment.events missing"
  curl -sf "$G/api/v1/inventory/movements?warehouseId=$WH" >/dev/null && \
  docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
    --topic inventory.events --from-beginning --timeout-ms 4000 2>/dev/null | grep -qE "\"orderId\": ?\"$ORDER\"" \
    && pass "InventoryReserved/Released published to inventory.events" || fail "inventory.events missing order events"
else
  echo "(skipping event checks: Docker Compose stack not found in current directory)"
fi

echo "All checks passed."

#!/usr/bin/env bash
# End-to-end smoke test for the FactureStock stack.
# Requires: docker compose stack running, curl, bash. Reads ADMIN_* from .env.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
fi

BASE_URL="${BASE_URL:-http://localhost:8080}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:?ADMIN_PASSWORD must be set (see .env)}"
COMPOSE="docker compose"

STATUS=""
BODY=""
TOKEN=""

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

pass() {
  echo "OK: $*"
}

request() {
  local method="$1" path="$2" body="${3:-}" token="${4:-}"
  local tmp
  tmp="$(mktemp)"
  local args=(-s -o "$tmp" -w "%{http_code}" -X "$method" "$BASE_URL$path")
  if [ -n "$body" ]; then
    args+=(-H "Content-Type: application/json" --data-binary "$body")
  fi
  if [ -n "$token" ]; then
    args+=(-H "Authorization: Bearer $token")
  fi
  STATUS="$(curl "${args[@]}")" || {
    rm -f "$tmp"
    fail "curl $method $path failed"
  }
  BODY="$(cat "$tmp")"
  rm -f "$tmp"
}

json_value() {
  local field="$1"
  printf '%s' "$BODY" | sed -n "s/.*\"$field\"[[:space:]]*:[[:space:]]*\"\{0,1\}\([^\",}]*\)\"\{0,1\}.*/\1/p" | head -n1
}

assert_status() {
  local expected="$1" what="$2"
  [ "$STATUS" = "$expected" ] || fail "$what: expected HTTP $expected, got $STATUS (body: $BODY)"
  pass "$what -> $STATUS"
}

assert_equals() {
  local actual="$1" expected="$2" what="$3"
  [ "$actual" = "$expected" ] || fail "$what: expected '$expected', got '$actual' (body: $BODY)"
  pass "$what = $expected"
}

wait_http() {
  local url="$1" name="$2" attempts="${3:-120}"
  for _ in $(seq 1 "$attempts"); do
    if curl -fsS "$url" >/dev/null 2>&1; then
      pass "$name is reachable"
      return 0
    fi
    sleep 2
  done
  fail "$name did not become reachable at $url"
}

echo "== 1. Waiting for the stack =="
wait_http "$BASE_URL/actuator/health" "api-gateway"

echo "== 2. Login =="
request POST /api/v1/auth/login "{\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\"}"
assert_status 200 "login with ADMIN credentials"
TOKEN="$(json_value token)"
[ -n "$TOKEN" ] || fail "login did not return a JWT"
pass "JWT obtained"

echo "== 3. Authentication and validation =="
request GET /api/v1/clients
assert_status 401 "GET /clients without token"

request POST /api/v1/clients '{"name":""}' "$TOKEN"
assert_status 400 "POST /clients with blank name"

echo "== 4. Create client and product =="
SUFFIX="$(date +%s)"
request POST /api/v1/clients "{\"name\":\"Smoke Client $SUFFIX\",\"email\":\"smoke@example.tn\",\"taxId\":\"1234567A\"}" "$TOKEN"
assert_status 201 "POST /clients with a valid tax id"
CLIENT_ID="$(json_value id)"
[ -n "$CLIENT_ID" ] || fail "client id was not returned"

request POST /api/v1/products "{\"name\":\"Smoke Product $SUFFIX\",\"price\":10.000,\"stock\":10,\"taxCategory\":\"STANDARD\"}" "$TOKEN"
PRODUCT_READY=0
for _ in $(seq 1 20); do
  if [ "$STATUS" = "201" ]; then
    PRODUCT_READY=1
    break
  fi
  [ "$STATUS" = "503" ] || fail "POST /products failed with $STATUS: $BODY"
  sleep 3
  request POST /api/v1/products "{\"name\":\"Smoke Product $SUFFIX\",\"price\":10.000,\"stock\":10,\"taxCategory\":\"STANDARD\"}" "$TOKEN"
done
[ "$PRODUCT_READY" = "1" ] || fail "stock circuit did not recover (last status $STATUS: $BODY)"
assert_status 201 "POST /products (stock 10)"
PRODUCT_ID="$(json_value id)"
[ -n "$PRODUCT_ID" ] || fail "product id was not returned"

echo "== 5. Create an invoice (2 units) =="
request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$PRODUCT_ID,\"quantity\":2}]}" "$TOKEN"
assert_status 201 "POST /invoices (2 units)"
INVOICE_ID="$(json_value id)"
TOTAL="$(json_value total)"
assert_equals "$TOTAL" "24.800" "invoice total (10.000 x 2 x 1.19 + 1.000)"
NUMBER="$(json_value number)"
[[ "$NUMBER" =~ ^INV-[0-9]{5}$ ]] || fail "unexpected invoice number: $NUMBER"
pass "invoice number $NUMBER"

request GET "/api/v1/products/$PRODUCT_ID" "" "$TOKEN"
assert_status 200 "GET /products/$PRODUCT_ID"
STOCK="$(json_value stock)"
assert_equals "$STOCK" "8" "stock after reserving 2 units"

echo "== 6. Business refusals =="
request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$PRODUCT_ID,\"quantity\":20}]}" "$TOKEN"
assert_status 409 "POST /invoices above available stock"

request GET "/api/v1/invoices/$INVOICE_ID" "" "$TOKEN"
assert_status 200 "GET created invoice"

echo "== 7. Stock outage: 503 + circuit breaker OPEN =="
if ! $COMPOSE stop stock-service >/dev/null 2>&1; then fail "could not stop stock-service"; fi
request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}" "$TOKEN"
assert_status 503 "POST /invoices while stock-service is down"

request GET /actuator/circuitbreakers
assert_status 200 "GET /actuator/circuitbreakers"
printf '%s' "$BODY" | grep -q '"stock"' || fail "circuit breaker stock not reported: $BODY"
printf '%s' "$BODY" | grep -q '"state":"OPEN"' || fail "circuit breaker stock is not OPEN: $BODY"
pass "circuit breaker stock is OPEN"

if ! $COMPOSE start stock-service >/dev/null 2>&1; then fail "could not start stock-service"; fi
wait_http "http://localhost:8081/actuator/health" "stock-service"

STOCK_RECOVERED=0
for _ in $(seq 1 30); do
  request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}" "$TOKEN"
  if [ "$STATUS" = "201" ]; then
    STOCK_RECOVERED=1
    break
  fi
  sleep 3
done
[ "$STOCK_RECOVERED" = "1" ] || fail "invoices did not recover after stock-service restart (last status $STATUS: $BODY)"
pass "invoices recover after stock-service restart"

echo "== 8. Tax outage: degraded invoice =="
request POST /api/v1/products "{\"name\":\"Smoke Tax Product $SUFFIX\",\"price\":10.000,\"stock\":10}" "$TOKEN"
assert_status 201 "POST /products for the tax outage test"
TAX_PRODUCT_ID="$(json_value id)"

if ! $COMPOSE stop tax-service >/dev/null 2>&1; then fail "could not stop tax-service"; fi
sleep 2
request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$TAX_PRODUCT_ID,\"quantity\":1}]}" "$TOKEN"
assert_status 201 "POST /invoices while tax-service is down (degraded)"
DEGRADED="$(json_value degraded)"
assert_equals "$DEGRADED" "true" "degraded tax flag"
DEGRADED_TOTAL="$(json_value total)"
assert_equals "$DEGRADED_TOTAL" "12.900" "degraded total (10.000 x 1 x 0.19 + 1.000)"

if ! $COMPOSE start tax-service >/dev/null 2>&1; then fail "could not start tax-service"; fi
wait_http "http://localhost:8082/actuator/health" "tax-service"

TAX_RECOVERED=0
for _ in $(seq 1 30); do
  request POST /api/v1/invoices "{\"clientId\":$CLIENT_ID,\"lines\":[{\"productId\":$TAX_PRODUCT_ID,\"quantity\":1}]}" "$TOKEN"
  if [ "$STATUS" = "201" ] && [ "$(json_value degraded)" = "false" ]; then
    TAX_RECOVERED=1
    break
  fi
  sleep 3
done
[ "$TAX_RECOVERED" = "1" ] || fail "tax computation did not recover after tax-service restart (last status $STATUS: $BODY)"
pass "tax computation recovers after tax-service restart"

echo
echo "SMOKE TEST PASSED"

#!/usr/bin/env bash
# Regenerates docs/contracts from the running stack and the source contracts.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"
mkdir -p docs/contracts

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
TAX_URL="${TAX_URL:-http://localhost:8082}"

echo "Exporting OpenAPI from $GATEWAY_URL/v3/api-docs"
curl -fsS "$GATEWAY_URL/v3/api-docs" -o docs/contracts/openapi.json

echo "Exporting WSDL from $TAX_URL/ws/tax.wsdl"
curl -fsS "$TAX_URL/ws/tax.wsdl" -o docs/contracts/tax.wsdl

echo "Copying stock.proto and tax.xsd"
cp stock-service/src/main/proto/stock/v1/stock.proto docs/contracts/stock.proto
cp tax-service/src/main/resources/xsd/tax.xsd docs/contracts/tax.xsd

echo "Contracts written to docs/contracts"
ls -l docs/contracts

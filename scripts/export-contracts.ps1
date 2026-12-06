#requires -Version 5.1
# Regenerates docs/contracts from the running stack and the source contracts.
$ErrorActionPreference = 'Stop'

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir
New-Item -ItemType Directory -Force docs/contracts | Out-Null

$GatewayUrl = if ($env:GATEWAY_URL) { $env:GATEWAY_URL } else { 'http://localhost:8080' }
$TaxUrl = if ($env:TAX_URL) { $env:TAX_URL } else { 'http://localhost:8082' }

Write-Host "Exporting OpenAPI from $GatewayUrl/v3/api-docs"
& curl.exe -fsS "$GatewayUrl/v3/api-docs" -o docs/contracts/openapi.json
if ($LASTEXITCODE -ne 0) { throw 'Could not export OpenAPI from the running gateway' }

Write-Host "Exporting WSDL from $TaxUrl/ws/tax.wsdl"
& curl.exe -fsS "$TaxUrl/ws/tax.wsdl" -o docs/contracts/tax.wsdl
if ($LASTEXITCODE -ne 0) { throw 'Could not export the WSDL from the running tax service' }

Write-Host 'Copying stock.proto and tax.xsd'
Copy-Item stock-service/src/main/proto/stock/v1/stock.proto docs/contracts/stock.proto -Force
Copy-Item tax-service/src/main/resources/xsd/tax.xsd docs/contracts/tax.xsd -Force

Write-Host 'Contracts written to docs/contracts'
Get-ChildItem docs/contracts | Format-Table Name, Length

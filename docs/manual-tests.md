# Tests manuels — FactureStock

Toutes les commandes supposent que la pile est démarrée depuis la racine du dépôt :

```bash
docker compose up -d --build --wait
```

Les identifiants administrateur viennent du fichier `.env` (`ADMIN_USERNAME`, `ADMIN_PASSWORD`).
Les exemples ci-dessous utilisent `admin` / `motdepasse` : adaptez-les.

## 1. Santé et documentation

```bash
curl -s http://localhost:8080/actuator/health
curl -s http://localhost:8081/actuator/health
curl -s http://localhost:8082/actuator/health
curl -s http://localhost:8080/v3/api-docs | head -c 400
```

PowerShell :

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
Invoke-RestMethod http://localhost:8082/actuator/health
```

## 2. Authentification JWT

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"motdepasse"}' | jq -r .token)
echo "$TOKEN"
```

Réponse attendue : `{"token":"<jeton JWT>","username":"admin"}`. Le jeton est valable 8 heures.
Un mauvais mot de passe renvoie `401` avec le message `Wrong username or password`.

PowerShell :

```powershell
$login = Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/auth/login `
  -ContentType 'application/json' `
  -Body (@{ username = 'admin'; password = 'motdepasse' } | ConvertTo-Json)
$headers = @{ Authorization = "Bearer $($login.token)" }
```

## 3. Clients (REST)

```bash
# Sans jeton : 401
curl -i http://localhost:8080/api/v1/clients

# Création : 201 + en-tête Location
curl -i -X POST http://localhost:8080/api/v1/clients \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Acme","email":"contact@acme.tn","phone":"+216 12 345 678","address":"Tunis","taxId":"1234567A"}'

# Liste / lecture / mise à jour / suppression
curl -s http://localhost:8080/api/v1/clients -H "Authorization: Bearer $TOKEN"
curl -s http://localhost:8080/api/v1/clients/1 -H "Authorization: Bearer $TOKEN"
curl -s -X PUT http://localhost:8080/api/v1/clients/1 \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Acme Renamed"}'
curl -i -X DELETE http://localhost:8080/api/v1/clients/1 -H "Authorization: Bearer $TOKEN"
```

Erreurs attendues :

- `404` : `{"timestamp":"...","status":404,"message":"Client 7 not found","errors":{}}`
- `400` + `errors.name` : nom vide.
- `409` : suppression d'un client utilisé par une facture.
- Un `taxId` invalide renvoie `400` avec le message du service fiscal ; si le service fiscal est arrêté, le client est accepté (mode dégradé) avec un avertissement dans les logs.

PowerShell :

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/v1/clients `
  -Headers $headers -ContentType 'application/json' `
  -Body (@{ name = 'Acme'; taxId = '1234567A' } | ConvertTo-Json)
```

## 4. Produits (REST + gRPC en coulisses)

```bash
curl -i -X POST http://localhost:8080/api/v1/products \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"Widget","price":10.000,"stock":10,"taxCategory":"STANDARD"}'

curl -s http://localhost:8080/api/v1/products -H "Authorization: Bearer $TOKEN"
curl -s http://localhost:8080/api/v1/products/1 -H "Authorization: Bearer $TOKEN"
curl -s -X POST http://localhost:8080/api/v1/products/sync-stock -H "Authorization: Bearer $TOKEN"
```

Le champ `stock` de la réponse vient de stock-service (appel gRPC server-streaming). Si
stock-service est indisponible, la valeur locale est utilisée.

Catégories de TVA : `STANDARD`, `INTERMEDIATE`, `REDUCED`, `EXEMPT` (défaut `STANDARD`).

## 5. Factures (REST)

```bash
curl -i -X POST http://localhost:8080/api/v1/invoices \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"clientId":1,"lines":[{"productId":1,"quantity":2}]}'

curl -s http://localhost:8080/api/v1/invoices -H "Authorization: Bearer $TOKEN"
```

Pour un produit à 10.000 TND et 2 unités : TVA 19 % = 3.800, timbre 1.000,
total TTC = **24.800 TND** (3 décimales). La réponse contient `number` (`INV-00001`),
`total`, `degraded` et les lignes.

- Quantité > stock : `409` (`FAILED_PRECONDITION` côté gRPC, refus non rejoué).
- Quantité <= 0 : `400`.
- Client ou produit inconnu : `404`.
- stock-service arrêté : `503` après 3 tentatives, avec `"message":"Stock service is temporarily unavailable, please try again later"`.

## 6. SOAP tax-service

WSDL généré : <http://localhost:8082/ws/tax.wsdl>.

```bash
curl -s -X POST http://localhost:8082/ws \
  -H 'Content-Type: text/xml; charset=utf-8' \
  --data-binary @- <<'XML'
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:tax="http://facturestock.com/tax/v1">
  <soapenv:Header/>
  <soapenv:Body>
    <tax:ValidateTaxIdRequest><tax:taxId>1234567A</tax:taxId></tax:ValidateTaxIdRequest>
  </soapenv:Body>
</soapenv:Envelope>
XML
```

Réponse attendue : `<valid>true</valid>`.

```bash
curl -s -X POST http://localhost:8082/ws \
  -H 'Content-Type: text/xml; charset=utf-8' \
  --data-binary @- <<'XML'
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:tax="http://facturestock.com/tax/v1">
  <soapenv:Header/>
  <soapenv:Body>
    <tax:ComputeTaxRequest>
      <tax:line><tax:description>Widget</tax:description><tax:amount>100.000</tax:amount><tax:category>STANDARD</tax:category></tax:line>
      <tax:line><tax:description>Book</tax:description><tax:amount>50.000</tax:amount><tax:category>REDUCED</tax:category></tax:line>
    </tax:ComputeTaxRequest>
  </soapenv:Body>
</soapenv:Envelope>
XML
```

Totaux attendus : `totalExcludingTax=150.000`, `totalTax=22.500`, `stampDuty=1.000`,
`totalIncludingTax=173.500`.

Faults attendus (HTTP 500, `faultcode` Client) :

- `taxId` vide : `INVALID_REQUEST: taxId must not be blank`.
- catégorie inconnue : `UNKNOWN_TAX_CATEGORY: 'XYZ' is not a known tax category`.

## 7. gRPC stock-service (grpcurl)

Le serveur expose la réflexion de service sur le port 9090 publié.

```bash
grpcurl -plaintext localhost:9090 list
grpcurl -plaintext localhost:9090 list facturestock.stock.v1.StockService

grpcurl -plaintext -d '{"productId":1,"quantity":10}' \
  localhost:9090 facturestock.stock.v1.StockService/SetStock

grpcurl -plaintext -d '{"productId":1}' \
  localhost:9090 facturestock.stock.v1.StockService/GetStock

grpcurl -plaintext -d '{"reference":"TEST-1","items":[{"productId":1,"quantity":2}]}' \
  localhost:9090 facturestock.stock.v1.StockService/ReserveStock

grpcurl -plaintext -d '{"reference":"TEST-1","items":[{"productId":1,"quantity":2}]}' \
  localhost:9090 facturestock.stock.v1.StockService/ReleaseStock

grpcurl -plaintext -d '{}' \
  localhost:9090 facturestock.stock.v1.StockService/StreamStockLevels

grpcurl -plaintext -d '{"lowStockOnly":true,"threshold":5}' \
  localhost:9090 facturestock.stock.v1.StockService/StreamStockLevels
```

Réserver plus que disponible renvoie `FAILED_PRECONDITION`; un produit inconnu renvoie
`NOT_FOUND`; une quantité nulle renvoie `INVALID_ARGUMENT`.

## 8. Résilience

Stock arrêté :

```bash
docker compose stop stock-service
# La création de facture répond 503 après 3 tentatives (300 ms puis 600 ms).
curl -s http://localhost:8080/actuator/circuitbreakers | jq '.circuitBreakers.stock.state'
# -> "OPEN"
docker compose start stock-service
# Après ~10 s (attente avant half-open), la création repart.
```

Fiscalité arrêtée :

```bash
docker compose stop tax-service
# La facture est créée (201) avec degraded=true : TVA locale 19 % + timbre 1.000.
docker compose start tax-service
```

## 9. Script automatisé

```bash
./scripts/smoke-test.sh
```

```powershell
.\scripts\smoke-test.ps1
```

Le script vérifie la santé, le login, les codes 201/400/401/409/503, les totaux, le stock,
l'ouverture du circuit `stock` et le mode dégradé fiscal.

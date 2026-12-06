# FactureStock

[![CI](https://github.com/OWNER/facturestock-soa/actions/workflows/ci.yml/badge.svg)](https://github.com/OWNER/facturestock-soa/actions/workflows/ci.yml)

Projet d'architecture SOA et services web : facturation avec gestion de stock. Trois
services métier (REST, gRPC, SOAP), chacun avec sa propre base PostgreSQL, derrière une API
Gateway qui valide les JWT, et une interface React servie par nginx.

> Remplacez `OWNER` dans le badge par votre compte GitHub une fois le dépôt publié.

## Architecture

```mermaid
flowchart LR
    Browser["Navigateur"] -->|"React / nginx :5173"| Frontend["frontend"]
    Frontend -->|"REST + JWT :8080"| Gateway["api-gateway"]
    Gateway -->|"REST /api/**"| Invoice["invoice-service :8080 interne"]
    Invoice -->|"gRPC 9090 (deadline 2 s)"| Stock["stock-service"]
    Invoice -->|"SOAP 8082"| Tax["tax-service"]
    Invoice --> InvoiceDb[("invoice-db")]
    Stock --> StockDb[("stock-db")]
    Tax --> TaxDb[("tax-db")]
```

Détails : [docs/architecture.md](docs/architecture.md) (diagrammes de séquence création de
facture, panne stock, panne fiscale) et [docs/data-model.md](docs/data-model.md) (modèle de
données des trois bases).

## Services et ports

| Service | Technologie | Port(s) hôte | Base |
|---|---|---|---|
| frontend | React 18 + Vite, nginx | 5173 | — |
| api-gateway | Spring Cloud Gateway (WebFlux) | 8080 | — |
| invoice-service | Spring Boot REST + JWT + OpenAPI | non publié (8080 interne) | `facturestock` |
| stock-service | Spring Boot gRPC | 9090, actuator 8081 | `stockdb` |
| tax-service | Spring Boot SOAP contract-first | 8082 | `taxdb` |
| invoice-db / stock-db / tax-db | PostgreSQL 16 alpine | non publiés | — |

Montants en **dinar tunisien (TND)**, 3 décimales, arrondis `HALF_UP`.

## Versions épinglées

Java 17, Spring Boot 3.3.13, Spring Cloud 2023.0.6, gRPC 1.63.0, protobuf 3.25.3,
net.devh 3.1.0.RELEASE, springdoc 2.6.0, Resilience4j 2.2.0, Testcontainers 1.21.4,
PostgreSQL 16 alpine.

## Démarrage

Prérequis : Docker Desktop avec Compose v2, JDK 17 (pour lancer les tests hors Docker),
Node 22 (uniquement pour le développement du frontend).

```bash
cp .env.example .env
# Renseigner DB_PASSWORD, JWT_SECRET (32 caractères minimum), ADMIN_USERNAME, ADMIN_PASSWORD
docker compose up -d --build --wait
```

Sous Windows PowerShell :

```powershell
Copy-Item .env.example .env
notepad .env
docker compose up -d --build --wait
```

- Interface : <http://localhost:5173>
- API via la gateway : <http://localhost:8080/api/v1>
- Swagger UI : <http://localhost:8080/swagger-ui.html>
- OpenAPI JSON : <http://localhost:8080/v3/api-docs>
- WSDL fiscal : <http://localhost:8082/ws/tax.wsdl>
- Santé : `http://localhost:8080/actuator/health` (et 8081, 8082)

Connexion avec `ADMIN_USERNAME` / `ADMIN_PASSWORD` du fichier `.env`.

Pour tout arrêter et supprimer les volumes : `docker compose down -v`.

## API REST (v1)

| Méthode | Chemin | Codes |
|---|---|---|
| POST | `/api/v1/auth/login` | 200, 401 |
| GET/POST | `/api/v1/clients` | 200, 201 + Location, 400, 409 |
| GET/PUT/DELETE | `/api/v1/clients/{id}` | 200, 204, 404, 409 |
| GET/POST | `/api/v1/products` | 200, 201 + Location, 400, 409 |
| GET/PUT/DELETE | `/api/v1/products/{id}` | 200, 204, 404, 409 |
| POST | `/api/v1/products/sync-stock` | 200, 503 |
| GET/POST | `/api/v1/invoices` | 200, 201 + Location, 400, 404, 409, 422, 503 |
| GET | `/api/v1/invoices/{id}` | 200, 404 |

Erreurs normalisées : `{timestamp, status, message, errors:{champ:message}}`.
Toutes les routes sauf login, actuator public et préflight OPTIONS exigent
`Authorization: Bearer <JWT>` (HS256, 8 heures).

## gRPC et SOAP

- `stock.proto` (package `facturestock.stock.v1`) : `GetStock`, `SetStock`, `ReserveStock`,
  `ReleaseStock`, `StreamStockLevels` (server streaming), réflexion activée. Réservations
  atomiques (tout ou rien), verrous pessimistes, messages d'erreur `NOT_FOUND`,
  `FAILED_PRECONDITION`, `INVALID_ARGUMENT`, `INTERNAL`.
- `tax.xsd` (`http://facturestock.com/tax/v1`) écrit avant le code : opérations
  `ValidateTaxId` et `ComputeTax`, WSDL généré à l'exécution, faults `Client` pour
  `INVALID_REQUEST` et `UNKNOWN_TAX_CATEGORY`.

## Résilience

- Timeouts explicites : gRPC `withDeadlineAfter(2000 ms)` sur chaque appel ; SOAP
  connexion 2000 ms / lecture 3000 ms ; gateway 2000 ms / 30 s.
- Retry avec backoff exponentiel (3 tentatives, 300 ms, multiplicateur 2) sur les échecs
  techniques uniquement.
- Circuit breakers `stock` et `tax` : fenêtre 6, minimum 3 appels, seuil 50 %,
  10 s en open, half-open automatique, refus métier ignorés.
- Fallback stock : `503` avec message explicite ; compensation `ReleaseStock` si la
  persistance échoue.
- Fallback fiscal : TVA locale 19 % + timbre 1.000, facture créée avec `degraded=true`.
- État des circuits : `GET /actuator/circuitbreakers`.

## Tests

72 tests Java au total (Docker requis pour Testcontainers) :

| Module | Tests | Contenu |
|---|---|---|
| stock-service | **16** | 8 unitaires `StockLevelServiceTest`, 8 intégrations gRPC/Testcontainers |
| tax-service | **26** | 15 `TaxIdValidatorTest`, 5 `TaxCalculationServiceTest`, 6 intégrations SOAP |
| invoice-service | **24** | 8 `InvoiceServiceTest`, 8 intégrations REST, 5 résilience stock, 3 résilience fiscalité |
| api-gateway | **6** | JWT, propagation, routes publiques, CORS et déduplication |

```bash
cd stock-service     && ./mvnw -B verify
cd ../tax-service    && ./mvnw -B verify
cd ../invoice-service && ./mvnw -B verify
cd ../api-gateway    && ./mvnw -B verify
```

Sur Windows PowerShell : `.\mvnw.cmd -B verify`.

### Test de fumée bout en bout

La pile doit tourner et `.env` contenir les identifiants admin.

```bash
./scripts/smoke-test.sh
```

```powershell
.\scripts\smoke-test.ps1
```

Le script vérifie : santé, login, codes 201/400/401/409/503, total `prix x 2 x 1.19 + 1.000`,
stock restant, circuit `stock` OPEN pendant la panne, reprise après redémarrage, facture
dégradée pendant la panne fiscale puis retour à la normale.

## Contrats et collection Postman

```bash
./scripts/export-contracts.sh      # ou .\scripts\export-contracts.ps1
```

Génère `docs/contracts/openapi.json`, `docs/contracts/tax.wsdl` depuis la pile en cours
d'exécution, et copie `stock.proto` et `tax.xsd`. La collection
[docs/postman/FactureStock.postman_collection.json](docs/postman/FactureStock.postman_collection.json)
(Collection v2.1) utilise `baseUrl` et `soapUrl` ; renseignez `adminUsername` et
`adminPassword`, puis exécutez « Login » : le jeton est stocké automatiquement.

Tests manuels détaillés (curl, PowerShell, grpcurl, SOAP) :
[docs/manual-tests.md](docs/manual-tests.md).

## CI

`.github/workflows/ci.yml` :

1. matrice `api-gateway`, `invoice-service`, `stock-service`, `tax-service` :
   `./mvnw -B verify`, rapports Surefire en artefacts ;
2. après succès : création d'un `.env` de CI, `docker compose up -d --build --wait`,
   `scripts/smoke-test.sh`, logs en cas d'échec, `docker compose down -v`.

## Sécurité et configuration

Aucun secret n'est versionné. `.env.example` ne contient que des valeurs fictives ;
`.env` est ignoré par Git.

| Variable | Rôle | Obligatoire |
|---|---|---|
| `DB_PASSWORD` | mot de passe des trois bases PostgreSQL | oui (`${VAR:?}`) |
| `JWT_SECRET` | clé HS256, 32 caractères minimum | oui (`${VAR:?}`) |
| `ADMIN_USERNAME` | compte créé au démarrage | défaut `admin` |
| `ADMIN_PASSWORD` | mot de passe admin ; vide = aucun compte créé | oui en pratique |

Variables optionnelles : `SERVER_PORT`, `DB_URL`, `DB_USERNAME`, `STOCK_GRPC_ADDRESS`,
`TAX_SOAP_URI`, `TAX_FALLBACK_RATE`, `TAX_FALLBACK_STAMP_DUTY`, `INVOICE_SERVICE_URL`.

## Organisation du dépôt

```
api-gateway/        Spring Cloud Gateway (WebFlux, JWT, CORS)
invoice-service/    REST /api/v1, orchestration gRPC + SOAP, Flyway V1/V2
stock-service/      gRPC + stock.proto, Flyway V1
tax-service/        SOAP contract-first, tax.xsd, WSDL généré, Flyway V1
frontend/           React + Vite, PDF côté client, nginx
docs/               architecture, modèle de données, contrats, Postman, tests manuels
scripts/            smoke-test et export des contrats (.sh + .ps1)
```

## Choix et limites assumés

- Les trois bases sont des instances PostgreSQL distinctes ; `stock_entry.product_id` n'a
  volontairement pas de clé étrangère vers `product` (bases séparées).
- La suppression d'un produit ne supprime pas son enregistrement de stock (aucun RPC de
  suppression dans le contrat) ; la synchronisation initiale se fait via
  `POST /api/v1/products/sync-stock`.
- La gateway ne publie pas invoice-service ni les bases ; seuls les ports de démonstration
  (8080, 5173, 8081, 9090, 8082) sont exposés.
- Le PDF de facture est généré côté navigateur avec jsPDF, sans stockage serveur.

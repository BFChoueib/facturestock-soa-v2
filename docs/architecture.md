# Architecture — FactureStock

## Vue d'ensemble

```mermaid
flowchart LR
    Browser["Navigateur<br/>React + Vite"] -->|HTTP 5173| Frontend["frontend<br/>nginx"]
    Frontend -->|REST + JWT<br/>localhost:8080| Gateway["api-gateway<br/>Spring Cloud Gateway"]
    Gateway -->|REST /api/**| Invoice["invoice-service<br/>REST 8080 (interne)"]
    Invoice -->|"gRPC (deadline 2 s)"| Stock["stock-service<br/>gRPC 9090 / actuator 8081"]
    Invoice -->|"SOAP (connect 2 s / read 3 s)"| Tax["tax-service<br/>SOAP 8082"]
    Invoice --> InvoiceDb[("invoice-db<br/>facturestock")]
    Stock --> StockDb[("stock-db<br/>stockdb")]
    Tax --> TaxDb[("tax-db<br/>taxdb")]
```

Chaque service possède sa propre base PostgreSQL : aucun accès croisé, aucune clé étrangère
inter-base. Les échanges passent uniquement par les contrats REST, gRPC et SOAP.

## Création d'une facture

```mermaid
sequenceDiagram
    autonumber
    actor U as Utilisateur (navigateur)
    participant G as api-gateway
    participant I as invoice-service
    participant T as tax-service (SOAP)
    participant S as stock-service (gRPC)
    participant DB as invoice-db

    U->>G: POST /api/v1/invoices + Bearer JWT
    G->>G: valide la signature HS256 et l'expiration
    G->>I: requête REST (headers préservés)
    I->>I: valide client, produits, quantités
    I->>T: ComputeTax(lignes avec catégories)
    alt tax-service disponible
        T-->>I: totalExcludingTax, totalTax, stampDuty, totalIncludingTax
    else indisponible après 3 tentatives
        I->>I: fallback local 19 % + timbre 1.000 (degraded)
    end
    I->>S: ReserveStock(référence, items) — deadline 2000 ms
    alt stock suffisant
        S-->>I: niveaux restants
    else refus métier
        S-->>I: FAILED_PRECONDITION -> 409
        I-->>U: 409, aucune facture persistée
    else indisponible
        S-->>I: UNAVAILABLE -> 503 après retries
        I-->>U: 503, aucune facture persistée
    end
    I->>DB: INSERT invoice + invoice_line (TransactionTemplate)
    alt échec de persistance
        I->>S: ReleaseStock (compensation)
        I-->>U: 500
    else succès
        DB-->>I: facture avec id
        I-->>G: 201 + Location + total TTC
        G-->>U: 201
    end
```

Ordre volontaire : impôt d'abord (sans effet de bord), réservation de stock ensuite
(compensable). La compensation est appelée si et seulement si la persistance échoue.

## Panne de stock-service

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant I as invoice-service
    participant S as stock-service
    participant CB as CircuitBreaker "stock"

    U->>I: POST /api/v1/invoices
    I->>S: ReserveStock (tentative 1)
    S--xI: UNAVAILABLE
    I->>S: ReserveStock (tentative 2, backoff 300 ms)
    S--xI: UNAVAILABLE
    I->>S: ReserveStock (tentative 3, backoff 600 ms)
    S--xI: UNAVAILABLE
    I->>CB: 3 échecs enregistrés
    CB->>CB: OPEN (seuil 50 %, min. 3 appels, fenêtre 6)
    I-->>U: 503 "Stock service is temporarily unavailable..."
    Note over CB: après 10 s, passage automatique en half-open (2 appels autorisés)
    Note over U,S: GET /actuator/circuitbreakers expose l'état OPEN
```

Les refus métier (`NOT_FOUND`, `FAILED_PRECONDITION`, `INVALID_ARGUMENT`) ne sont **jamais**
rejoués et n'ouvrent pas le circuit (ignore-exceptions).

## Panne de tax-service

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant I as invoice-service
    participant T as tax-service
    participant S as stock-service

    U->>I: POST /api/v1/invoices
    I->>T: ComputeTax (SOAP)
    T--xI: connexion refusée / timeout (3 tentatives)
    I->>I: fallback : sous-total x 0.19 + timbre 1.000
    Note right of I: log "DEGRADED MODE", degraded=true
    I->>S: ReserveStock
    S-->>I: OK
    I-->>U: 201 avec degraded=true et total local
```

Un fault SOAP `Client`/`Sender` (par exemple catégorie inconnue) est en revanche une erreur
métier : `422`, non rejouée, sans fallback.

## Décisions d'architecture

- **Contrat d'abord** : `tax.xsd` a été commité avant tout code du tax-service ; le WSDL est
  généré à l'exécution par `DefaultWsdl11Definition`.
- **gRPC** : `stock.proto` versionné (`facturestock.stock.v1`), un RPC unaire et un RPC
  server-streaming, deadline de 2 s sur chaque appel client, réflexion activée.
- **Bases séparées** : pas de clé étrangère entre `stock_entry.product_id` et la table
  `product` d'invoice-service ; la cohérence est assurée par l'orchestration REST/gRPC.
- **Transactions** : seule la persistance de la facture est transactionnelle côté base ;
  les appels distants sont hors transaction pour éviter de verrouiller une connexion JDBC
  pendant un appel réseau.
- **Sécurité** : JWT HS256 émis par invoice-service, validé par la gateway et par
  invoice-service (défense en profondeur). La gateway ne route que les appels authentifiés
  (sauf login, actuator public et préflight CORS).

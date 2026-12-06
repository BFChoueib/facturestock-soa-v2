# Modèle de données — FactureStock

Trois bases PostgreSQL distinctes, une par service. Aucune clé étrangère inter-base.

## invoice-db (invoice-service)

```mermaid
erDiagram
    CLIENT ||--o{ INVOICE : "passe"
    INVOICE ||--|{ INVOICE_LINE : "contient"
    PRODUCT ||--o{ INVOICE_LINE : "référence"

    CLIENT {
        bigint id PK
        varchar name
        varchar email
        varchar phone
        varchar address
        varchar tax_id
    }
    PRODUCT {
        bigint id PK
        varchar name
        numeric price
        integer stock
        varchar tax_category
    }
    INVOICE {
        bigint id PK
        bigint client_id FK
        date date
        numeric total
    }
    INVOICE_LINE {
        bigint id PK
        bigint invoice_id FK
        bigint product_id FK
        integer quantity
        numeric unit_price
    }
    APP_USER {
        bigint id PK
        varchar username UK
        varchar password
    }
```

| Table | Colonnes | Contraintes |
|---|---|---|
| `client` | id, name, email, phone, address, tax_id | PK id ; name obligatoire |
| `product` | id, name, price, stock, tax_category | PK id ; prix >= 0 ; catégorie par défaut `STANDARD` |
| `invoice` | id, client_id, date, total | PK id ; FK client_id vers client ; total scale 3 |
| `invoice_line` | id, invoice_id, product_id, quantity, unit_price | FKs internes ; suppression en cascade avec la facture |
| `app_user` | id, username, password | username unique ; mot de passe BCrypt |

Le numéro de facture (`INV-00001`) est calculé à partir de l'identifiant et n'est pas stocké.

## stock-db (stock-service)

```mermaid
erDiagram
    STOCK_ENTRY {
        bigint product_id PK
        integer quantity
    }
```

| Table | Colonnes | Contraintes |
|---|---|---|
| `stock_entry` | product_id, quantity | PK product_id ; quantité entière |

**Pas de clé étrangère** vers `product` : la table appartient à une autre base, gérée par
invoice-service. L'identifiant est une référence logique ; les deux services sont déployés
et sauvegardés séparément.

## tax-db (tax-service)

```mermaid
erDiagram
    TAX_RATE {
        varchar category PK
        numeric rate
    }
```

| Table | Colonnes | Contraintes |
|---|---|---|
| `tax_rate` | category, rate | PK category ; taux à 4 décimales |

Taux semés au démarrage : `STANDARD 0.1900`, `INTERMEDIATE 0.1300`, `REDUCED 0.0700`,
`EXEMPT 0.0000`.

## Migrations Flyway

| Service | Migration | Contenu |
|---|---|---|
| invoice-service | `V1__init.sql` | Schéma initial (client, product, invoice, invoice_line, app_user) |
| invoice-service | `V2__tax_fields.sql` | Ajout de `client.tax_id` et `product.tax_category` |
| stock-service | `V1__init.sql` | Table `stock_entry` |
| tax-service | `V1__init.sql` | Table `tax_rate` |

`spring.jpa.hibernate.ddl-auto=validate` : Hibernate ne modifie jamais le schéma, Flyway en
est l'unique source de vérité.

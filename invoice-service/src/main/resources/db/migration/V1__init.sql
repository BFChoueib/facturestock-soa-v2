CREATE TABLE client (
    id      BIGSERIAL PRIMARY KEY,
    name    VARCHAR(100) NOT NULL,
    email   VARCHAR(100),
    phone   VARCHAR(20),
    address VARCHAR(200)
);

CREATE TABLE product (
    id    BIGSERIAL PRIMARY KEY,
    name  VARCHAR(100)  NOT NULL,
    price NUMERIC(12, 3) NOT NULL,
    stock INTEGER       NOT NULL DEFAULT 0
);

CREATE TABLE invoice (
    id        BIGSERIAL PRIMARY KEY,
    client_id BIGINT       NOT NULL REFERENCES client (id),
    date      DATE         NOT NULL,
    total     NUMERIC(12, 3) NOT NULL
);

CREATE TABLE invoice_line (
    id         BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT         NOT NULL REFERENCES invoice (id) ON DELETE CASCADE,
    product_id BIGINT         NOT NULL REFERENCES product (id),
    quantity   INTEGER        NOT NULL,
    unit_price NUMERIC(12, 3) NOT NULL
);

CREATE TABLE app_user (
    id       BIGSERIAL PRIMARY KEY,
    username VARCHAR(50)  NOT NULL UNIQUE,
    password VARCHAR(100) NOT NULL
);

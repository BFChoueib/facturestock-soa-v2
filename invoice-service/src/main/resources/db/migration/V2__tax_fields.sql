-- Columns added when the tax-authority integration became mandatory (section D).
ALTER TABLE client
    ADD COLUMN tax_id VARCHAR(30);

ALTER TABLE product
    ADD COLUMN tax_category VARCHAR(30) NOT NULL DEFAULT 'STANDARD';

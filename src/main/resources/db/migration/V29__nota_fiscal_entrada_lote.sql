-- Lote e validade de cada item da NF-e (grupo <rastro>, ou <med> nas notas antigas).
-- Depois da entrada confirmada, alimenta a lista de validades do estoque central.
ALTER TABLE nota_fiscal_entrada_item
    ADD CONSTRAINT uk_nota_fiscal_item_id_tenant UNIQUE (id, empresa_id);

CREATE TABLE nota_fiscal_entrada_lote (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    item_id CHAR(36) NOT NULL,
    numero_lote VARCHAR(20) NOT NULL,
    quantidade DECIMAL(15,3) NULL,
    data_fabricacao DATE NULL,
    data_validade DATE NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT ck_nota_fiscal_lote_quantidade CHECK (quantidade IS NULL OR quantidade > 0),
    CONSTRAINT fk_nota_fiscal_lote_item_tenant FOREIGN KEY (item_id, empresa_id)
        REFERENCES nota_fiscal_entrada_item (id, empresa_id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE INDEX idx_nota_fiscal_lote_validade ON nota_fiscal_entrada_lote (empresa_id, data_validade);
CREATE INDEX idx_nota_fiscal_lote_item ON nota_fiscal_entrada_lote (item_id);

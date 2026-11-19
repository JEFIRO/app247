-- Unidades por embalagem lembradas por fornecedor: a próxima NF-e com o mesmo produto do fornecedor
-- (código dele + unidade da nota) já chega com o fator preenchido.
CREATE TABLE fator_conversao_fornecedor (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    emitente_cnpj VARCHAR(14) NOT NULL,
    codigo_fornecedor VARCHAR(60) NOT NULL,
    unidade_comercial VARCHAR(6) NOT NULL,
    fator_conversao DECIMAL(15,3) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_fator_fornecedor UNIQUE (empresa_id, emitente_cnpj, codigo_fornecedor, unidade_comercial),
    CONSTRAINT ck_fator_fornecedor_positivo CHECK (fator_conversao > 0),
    CONSTRAINT fk_fator_fornecedor_empresa FOREIGN KEY (empresa_id) REFERENCES empresa (id)
) ENGINE=InnoDB;

-- Fator informado na revisão ou vindo da memória: deixa de pedir "confira as unidades".
ALTER TABLE nota_fiscal_entrada_item
    ADD COLUMN fator_confirmado BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN fator_lembrado BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE nota_fiscal_entrada_item SET fator_confirmado = TRUE WHERE fator_conversao <> 1;

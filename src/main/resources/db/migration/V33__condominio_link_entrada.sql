-- Link fixo de entrada do App Cliente: um código por Condomínio, para o QR na parede da loja
-- e o link no grupo do condomínio. Não expira; o gestor gera outro para invalidar o anterior.
-- Só registra a qual Condomínio a conta pertence: não verifica CPF nem reivindica compras.
CREATE TABLE condominio_link_entrada (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    condominio_id CHAR(36) NOT NULL,
    codigo VARCHAR(16) NOT NULL,
    gerado_por_user_id CHAR(36) NOT NULL,
    gerado_em DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_condominio_link_entrada_condominio UNIQUE (condominio_id),
    CONSTRAINT uk_condominio_link_entrada_codigo UNIQUE (codigo),
    CONSTRAINT fk_condominio_link_entrada_empresa FOREIGN KEY (empresa_id) REFERENCES empresa (id),
    CONSTRAINT fk_condominio_link_entrada_condominio_tenant
        FOREIGN KEY (condominio_id, empresa_id) REFERENCES condominio (id, empresa_id),
    CONSTRAINT fk_condominio_link_entrada_gerado_por FOREIGN KEY (gerado_por_user_id) REFERENCES users (id)
) ENGINE=InnoDB;

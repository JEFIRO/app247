-- Sugestões de produto enviadas pelos moradores no App Cliente.
-- Cada linha é um morador sugerindo um nome; o painel agrupa por condomínio + nome normalizado.
-- O status pertence ao grupo e serve só para organização interna do operador (o morador não o vê).
CREATE TABLE sugestao_produto (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    condominio_id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    nome VARCHAR(120) NOT NULL,
    nome_normalizado VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sugestao_produto_morador UNIQUE (user_id, condominio_id, nome_normalizado),
    CONSTRAINT fk_sugestao_produto_condominio_tenant FOREIGN KEY (condominio_id, empresa_id)
        REFERENCES condominio (id, empresa_id),
    CONSTRAINT fk_sugestao_produto_user_tenant FOREIGN KEY (user_id, empresa_id)
        REFERENCES users (id, empresa_id),
    INDEX idx_sugestao_produto_grupo (empresa_id, condominio_id, nome_normalizado),
    INDEX idx_sugestao_produto_status (empresa_id, status, created_at)
) ENGINE=InnoDB;

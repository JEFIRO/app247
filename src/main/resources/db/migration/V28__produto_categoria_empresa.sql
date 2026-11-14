-- Categorias de produto passam a ser da Empresa (antes: lista fixa no código), cada uma com a
-- margem sobre o custo usada para sugerir o preço de venda na entrada por NF-e.
CREATE TABLE produto_categoria (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    nome VARCHAR(60) NOT NULL,
    margem_percentual DECIMAL(7,2) NULL,
    ativo BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_produto_categoria_id_empresa UNIQUE (id, empresa_id),
    CONSTRAINT uk_produto_categoria_empresa_nome UNIQUE (empresa_id, nome),
    CONSTRAINT fk_produto_categoria_empresa FOREIGN KEY (empresa_id) REFERENCES empresa (id),
    CONSTRAINT ck_produto_categoria_margem CHECK (margem_percentual IS NULL OR margem_percentual BETWEEN 0 AND 1000)
) ENGINE=InnoDB;

-- Regra da Empresa: custo menor numa nova entrada não baixa o preço já praticado.
ALTER TABLE empresa ADD COLUMN nao_reduzir_preco BOOLEAN NOT NULL DEFAULT TRUE;

-- As cinco categorias iniciais de toda Empresa.
INSERT INTO produto_categoria (id, empresa_id, nome, ativo, created_at, updated_at)
SELECT UUID(), e.id, p.nome, TRUE, NOW(6), NOW(6)
  FROM empresa e
 CROSS JOIN (SELECT 'Bebidas' AS nome UNION ALL SELECT 'Salgados' UNION ALL SELECT 'Doces'
             UNION ALL SELECT 'Gelados' UNION ALL SELECT 'Mercearia') p;

-- De/para da lista antiga para os nomes novos.
CREATE TABLE tmp_categoria_legado (codigo VARCHAR(50) NOT NULL PRIMARY KEY, nome VARCHAR(60) NOT NULL);
INSERT INTO tmp_categoria_legado (codigo, nome) VALUES
 ('BEBIDA', 'Bebidas'), ('SALGADINHOS', 'Salgados'), ('PETISCOS', 'Salgados'), ('DOCES', 'Doces'),
 ('CONGELADOS', 'Gelados'), ('ALIMENTOS', 'Mercearia'), ('GRAOS', 'Mercearia'), ('MASSAS', 'Mercearia'),
 ('ENLATADOS', 'Mercearia'), ('MATINAIS', 'Mercearia'), ('TEMPEROS', 'Mercearia'), ('LIMPEZA', 'Limpeza'),
 ('HIGIENE', 'Higiene'), ('PADARIA', 'Padaria'), ('LATICINIOS', 'Laticínios'), ('FRUTAS', 'Frutas'),
 ('VERDURAS', 'Verduras'), ('LEGUMES', 'Legumes'), ('CARNES', 'Carnes'), ('FRIOS', 'Frios'),
 ('UTILIDADES', 'Utilidades'), ('PET', 'Pet'), ('INFANTIL', 'Infantil'), ('ELETRONICOS', 'Eletrônicos'),
 ('PAPELARIA', 'Papelaria'), ('DESCARTAVEIS', 'Descartáveis'), ('OUTROS', 'Outros');

-- Categorias antigas que a Empresa já usa e não caem nas cinco iniciais continuam existindo.
INSERT INTO produto_categoria (id, empresa_id, nome, ativo, created_at, updated_at)
SELECT UUID(), u.empresa_id, u.nome, TRUE, NOW(6), NOW(6)
  FROM (SELECT DISTINCT x.empresa_id, l.nome
          FROM (SELECT empresa_id, categoria FROM produto
                UNION SELECT empresa_id, categoria FROM nota_fiscal_entrada_item WHERE categoria IS NOT NULL) x
          JOIN tmp_categoria_legado l ON l.codigo = x.categoria) u
 WHERE NOT EXISTS (SELECT 1 FROM produto_categoria c WHERE c.empresa_id = u.empresa_id AND c.nome = u.nome);

ALTER TABLE produto ADD COLUMN categoria_id CHAR(36) NULL AFTER categoria;
UPDATE produto p
  JOIN tmp_categoria_legado l ON l.codigo = p.categoria
  JOIN produto_categoria c ON c.empresa_id = p.empresa_id AND c.nome = l.nome
   SET p.categoria_id = c.id;
-- Valor fora da lista antiga (não deveria existir) cai em Mercearia.
UPDATE produto p
  JOIN produto_categoria c ON c.empresa_id = p.empresa_id AND c.nome = 'Mercearia'
   SET p.categoria_id = c.id
 WHERE p.categoria_id IS NULL;
ALTER TABLE produto MODIFY categoria_id CHAR(36) NOT NULL,
    ADD CONSTRAINT fk_produto_categoria FOREIGN KEY (categoria_id, empresa_id)
        REFERENCES produto_categoria (id, empresa_id),
    DROP COLUMN categoria;

ALTER TABLE nota_fiscal_entrada_item ADD COLUMN categoria_id CHAR(36) NULL AFTER categoria,
    ADD COLUMN preco_atual DECIMAL(15,6) NULL AFTER preco_venda,
    ADD COLUMN preco_automatico BOOLEAN NOT NULL DEFAULT FALSE AFTER preco_atual;
UPDATE nota_fiscal_entrada_item i
  JOIN tmp_categoria_legado l ON l.codigo = i.categoria
  JOIN produto_categoria c ON c.empresa_id = i.empresa_id AND c.nome = l.nome
   SET i.categoria_id = c.id;
ALTER TABLE nota_fiscal_entrada_item
    ADD CONSTRAINT fk_nota_fiscal_entrada_item_categoria FOREIGN KEY (categoria_id, empresa_id)
        REFERENCES produto_categoria (id, empresa_id),
    DROP COLUMN categoria;

DROP TABLE tmp_categoria_legado;

-- Certificado digital A1 da Empresa, usado para buscar NF-e na SEFAZ pela chave.
-- O .pfx e a senha ficam cifrados (AES-GCM) com a chave CERTIFICADO_DIGITAL_KEY, que não está no banco.
CREATE TABLE empresa_certificado_digital (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    titular VARCHAR(255) NOT NULL,
    cnpj VARCHAR(14) NOT NULL,
    valido_de DATETIME(6) NOT NULL,
    valido_ate DATETIME(6) NOT NULL,
    pfx_cifrado LONGBLOB NOT NULL,
    senha_cifrada VARBINARY(512) NOT NULL,
    created_by CHAR(36) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_empresa_certificado_digital_empresa UNIQUE (empresa_id),
    CONSTRAINT fk_empresa_certificado_digital_empresa FOREIGN KEY (empresa_id) REFERENCES empresa (id),
    CONSTRAINT fk_empresa_certificado_digital_usuario_tenant FOREIGN KEY (created_by, empresa_id)
        REFERENCES users (id, empresa_id)
) ENGINE=InnoDB;

-- Convite para funcionário (GERENTE/ADMIN) entrar na equipe de uma Empresa.
-- Só o hash SHA-256 do token é guardado; o token puro sai uma vez no link enviado por e-mail.
CREATE TABLE convite_equipe (
    id CHAR(36) NOT NULL,
    empresa_id CHAR(36) NOT NULL,
    nome VARCHAR(100) NOT NULL,
    email VARCHAR(180) NOT NULL,
    papel VARCHAR(30) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    created_by_user_id CHAR(36) NOT NULL,
    accepted_by_user_id CHAR(36) NULL,
    expires_at DATETIME(6) NOT NULL,
    accepted_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_convite_equipe_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_convite_equipe_empresa FOREIGN KEY (empresa_id) REFERENCES empresa (id),
    CONSTRAINT fk_convite_equipe_created_by_tenant
        FOREIGN KEY (created_by_user_id, empresa_id) REFERENCES users (id, empresa_id),
    CONSTRAINT fk_convite_equipe_accepted_by FOREIGN KEY (accepted_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_convite_equipe_papel CHECK (papel IN ('ADMIN', 'GERENTE')),
    CONSTRAINT ck_convite_equipe_aceite
        CHECK ((accepted_at IS NULL AND accepted_by_user_id IS NULL)
            OR (accepted_at IS NOT NULL AND accepted_by_user_id IS NOT NULL)),
    CONSTRAINT ck_convite_equipe_final CHECK (accepted_at IS NULL OR revoked_at IS NULL)
) ENGINE=InnoDB;

CREATE INDEX idx_convite_equipe_empresa_email ON convite_equipe (empresa_id, email, accepted_at, revoked_at);

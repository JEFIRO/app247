package com.jefiro.app247.domain.model.auth;

/**
 * PLATAFORMA é o dono da plataforma: sem Empresa, enxerga todos os tenants pelas rotas /plataforma/**.
 * Nenhum endpoint concede esse papel; ele só é atribuído direto no banco.
 */
public enum RoleUser {
    PLATAFORMA,
    ADMIN,
    GERENTE,
    PORTARIA,
    MORADOR,
    USER
}

package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.domain.model.auth.RoleUser;

/** Campos nulos não mudam. Papel aceito: GERENTE ou ADMIN. */
public record AtualizarMembroEquipeRequest(RoleUser papel, Boolean ativo) {
}

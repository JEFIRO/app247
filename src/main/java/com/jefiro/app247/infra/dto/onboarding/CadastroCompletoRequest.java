package com.jefiro.app247.infra.dto.onboarding;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.jefiro.app247.domain.model.dto.CondominioRequest;
import com.jefiro.app247.domain.model.dto.EmpresaRequest;
import com.jefiro.app247.domain.model.dto.TerminalRequest;
import com.jefiro.app247.domain.model.dto.UserRequestDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Cadastro de uma Empresa nova: gestor e Empresa são obrigatórios. Condomínio
 * e Terminal são opcionais (o painel cadastra os dois depois); o Terminal só
 * é criado junto com um Condomínio.
 */
public record CadastroCompletoRequest(
        @NotNull @Valid @JsonAlias("user") UserRequestDTO gestor,
        @NotNull @Valid EmpresaRequest empresa,
        @Valid CondominioRequest condominio,
        @Valid TerminalRequest terminal
) {
}

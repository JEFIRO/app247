package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.domain.model.auth.RoleUser;

import java.time.Instant;

/** O que a tela de aceite mostra antes de o funcionário informar CPF e senha. */
public record ConviteEquipePublicoResponse(
        String empresaNome,
        String nome,
        String emailMascarado,
        RoleUser papel,
        Instant expiresAt
) {
}

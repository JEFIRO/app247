package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;

import java.time.Instant;

public record MembroEquipeResponse(
        String id,
        String nome,
        String sobrenome,
        String email,
        RoleUser papel,
        boolean ativo,
        Instant ultimoLogin,
        Instant createdAt
) {
    public static MembroEquipeResponse from(User user) {
        return new MembroEquipeResponse(user.getIdUser(), user.getNome(), user.getSobrenome(), user.getEmail(),
                user.getRole(), Boolean.TRUE.equals(user.getAtivo()), user.getUltimoLogin(), user.getCreatedAt());
    }
}

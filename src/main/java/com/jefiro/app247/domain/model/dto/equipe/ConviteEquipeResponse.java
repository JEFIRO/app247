package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.domain.model.ConviteEquipe;
import com.jefiro.app247.domain.model.auth.RoleUser;

import java.time.Instant;

/**
 * {@code token} e {@code link} só vêm na criação (o banco guarda apenas o hash): servem para o
 * ADMIN repassar o convite por outro canal se o e-mail não chegar. {@code link} é nulo quando
 * EQUIPE_CONVITE_URL não está configurada.
 */
public record ConviteEquipeResponse(
        String id,
        String nome,
        String email,
        RoleUser papel,
        Instant expiresAt,
        Instant createdAt,
        String token,
        String link
) {
    public static ConviteEquipeResponse from(ConviteEquipe convite) {
        return from(convite, null, null);
    }

    public static ConviteEquipeResponse from(ConviteEquipe convite, String token, String link) {
        return new ConviteEquipeResponse(convite.getId(), convite.getNome(), convite.getEmail(),
                convite.getPapel(), convite.getExpiresAt(), convite.getCreatedAt(), token, link);
    }
}

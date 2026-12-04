package com.jefiro.app247.domain.model.dto.equipe;

/** Mensagem da fila Redis do e-mail de convite; {@code link} pode ser nulo (URL não configurada). */
public record ConviteEquipeEmailRequest(
        String email,
        String nome,
        String empresaNome,
        String papel,
        String token,
        String link,
        String expiraEm
) {
}

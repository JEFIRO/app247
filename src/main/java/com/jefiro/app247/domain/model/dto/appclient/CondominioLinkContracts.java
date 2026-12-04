package com.jefiro.app247.domain.model.dto.appclient;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class CondominioLinkContracts {
    private CondominioLinkContracts() {}

    /**
     * Link fixo do Condomínio para o admin imprimir o QR e compartilhar. {@code url} é nulo
     * quando {@code APP_CLIENTE_LINK_ENTRADA_URL} não está configurada no servidor.
     */
    public record LinkEntradaResponse(
            String condominioId,
            String condominioNome,
            String codigo,
            String url,
            Instant geradoEm
    ) {}

    /** Prévia para o App Cliente confirmar a entrada. {@code vinculoAtual}: NENHUM, ESTE_CONDOMINIO ou OUTRO_CONDOMINIO. */
    public record LinkEntradaPreviewResponse(
            String codigo,
            String empresaNome,
            String condominioNome,
            String vinculoAtual
    ) {}

    public record EntrarCondominioRequest(
            @NotBlank @Size(max = 32) String codigo
    ) {}
}

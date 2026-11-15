package com.jefiro.app247.domain.model.dto.sugestao;

import com.jefiro.app247.domain.model.enum_type.StatusSugestaoProduto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class SugestaoProdutoContracts {
    private SugestaoProdutoContracts() {}

    /** App Cliente: o morador informa somente o nome do produto. */
    public record SugestaoRequest(@NotBlank @Size(min = 2, max = 120) String nome) {}

    /** O morador recebe só a confirmação; status e decisão nunca são devolvidos. */
    public record SugestaoResponse(boolean recebida) {}

    /** Painel: sugestões agrupadas por condomínio + nome normalizado, sem identificar moradores. */
    public record SugestaoGrupoResponse(
            String condominioId,
            String condominioNome,
            String nomeNormalizado,
            String nome,
            long moradores,
            Instant ultimaSugestaoEm,
            StatusSugestaoProduto status) {}

    public record SugestaoStatusRequest(
            @NotBlank String condominioId,
            @NotBlank @Size(max = 120) String nomeNormalizado,
            @NotNull StatusSugestaoProduto status) {}

    public record SugestaoStatusResponse(int atualizadas, StatusSugestaoProduto status) {}
}

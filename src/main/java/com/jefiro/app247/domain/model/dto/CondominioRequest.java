package com.jefiro.app247.domain.model.dto;

import com.jefiro.app247.infra.validation.CnpjValido;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CondominioRequest(
        @NotBlank(message = "Nome do condomínio é obrigatório")
        @Size(max = 150, message = "Nome do condomínio deve ter no máximo 150 caracteres")
        String nome,
        // O admin envia "" quando o campo fica vazio; aceita sem máscara ou no formato pontuado,
        // numérico ou alfanumérico (letras só nas 12 primeiras posições).
        @Pattern(regexp = "|[0-9A-Z]{12}\\d{2}|[0-9A-Z]{2}\\.[0-9A-Z]{3}\\.[0-9A-Z]{3}/[0-9A-Z]{4}-\\d{2}",
                message = "CNPJ inválido")
        @CnpjValido
        String cnpj,
        @Valid
        EnderecoDTO endereco
) {
    /** CNPJ alfanumérico: letras sempre em maiúsculas, para validar e gravar de um jeito só. */
    public CondominioRequest {
        if (cnpj != null) cnpj = cnpj.trim().toUpperCase();
    }
}

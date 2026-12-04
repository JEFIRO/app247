package com.jefiro.app247.domain.model.dto.plataforma;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Toda ação do dono da plataforma exige motivo, gravado no AuditLog do tenant afetado. */
public record PlataformaStatusRequest(
        @NotNull(message = "Informe se o recurso fica ativo")
        Boolean ativo,

        @NotBlank(message = "Motivo obrigatório")
        @Size(min = 5, max = 255, message = "Motivo deve ter entre 5 e 255 caracteres")
        String motivo
) {
}

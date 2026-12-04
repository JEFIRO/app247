package com.jefiro.app247.domain.model.dto.equipe;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConviteEquipeTokenRequest(
        @NotBlank(message = "Token obrigatório")
        @Size(max = 200, message = "Token inválido")
        String token
) {
}

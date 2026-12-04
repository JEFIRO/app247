package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.domain.model.auth.RoleUser;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Papel aceito: GERENTE ou ADMIN (os demais são recusados no service com STAFF_ROLE_INVALID). */
public record ConviteEquipeRequest(
        @NotBlank(message = "Nome obrigatório")
        @Size(max = 100, message = "Nome deve ter no máximo 100 caracteres")
        String nome,

        @NotBlank(message = "Email obrigatório")
        @Email(message = "Email inválido")
        @Size(max = 180, message = "Email deve ter no máximo 180 caracteres")
        String email,

        @NotNull(message = "Papel obrigatório")
        RoleUser papel
) {
}

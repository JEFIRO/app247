package com.jefiro.app247.domain.model.dto.equipe;

import com.jefiro.app247.infra.validation.CpfValido;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * CPF sem conta: cria a conta com {@code senha} (8 a 72), o e-mail do convite e o nome informado.
 * CPF com conta sem Empresa (cadastro do App Cliente): {@code senha} deve ser a senha atual dessa conta.
 */
public record AceitarConviteEquipeRequest(
        @NotBlank(message = "Token obrigatório")
        @Size(max = 200, message = "Token inválido")
        String token,

        @NotBlank(message = "CPF obrigatório")
        @Pattern(regexp = "\\d{11}", message = "CPF deve conter 11 dígitos numéricos")
        @CpfValido
        String cpf,

        @NotBlank(message = "Senha obrigatória")
        @Size(min = 8, max = 72, message = "Senha deve ter entre 8 e 72 caracteres")
        String senha,

        @Size(max = 100, message = "Sobrenome deve ter no máximo 100 caracteres")
        String sobrenome
) {
}

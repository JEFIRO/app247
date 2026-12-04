package com.jefiro.app247.domain.model.dto.plataforma;

import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;

import java.time.Instant;

/** CPF sai mascarado: o painel identifica a conta sem expor o documento inteiro. */
public record PlataformaUsuarioResponse(
        String id,
        String nome,
        String sobrenome,
        String email,
        String cpfMascarado,
        RoleUser role,
        boolean ativo,
        String empresaId,
        String empresaNome,
        Instant ultimoLogin,
        Instant createdAt
) {
    public static PlataformaUsuarioResponse from(User user) {
        var empresa = user.getEmpresa();
        return new PlataformaUsuarioResponse(
                user.getIdUser(), user.getNome(), user.getSobrenome(), user.getEmail(),
                mascararCpf(user.getCpf()), user.getRole(), Boolean.TRUE.equals(user.getAtivo()),
                empresa != null ? empresa.getId() : null,
                empresa != null ? empresa.getNomeFantasia() : null,
                user.getUltimoLogin(), user.getCreatedAt());
    }

    static String mascararCpf(String cpf) {
        if (cpf == null || cpf.length() != 11) return null;
        return "***." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-**";
    }
}

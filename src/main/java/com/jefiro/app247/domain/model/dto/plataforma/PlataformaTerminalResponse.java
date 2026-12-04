package com.jefiro.app247.domain.model.dto.plataforma;

import com.jefiro.app247.domain.model.enum_type.TerminalLifecycleState;
import com.jefiro.app247.domain.model.enum_type.TerminalStatus;
import com.jefiro.app247.domain.model.terminal.Terminal;

import java.time.Instant;

public record PlataformaTerminalResponse(
        String id,
        String nome,
        String codigo,
        String empresaId,
        String empresaNome,
        String condominioId,
        String condominioNome,
        boolean ativo,
        TerminalLifecycleState lifecycleState,
        TerminalStatus status,
        Instant lastPing,
        boolean online,
        String versaoSoftware
) {
    public static PlataformaTerminalResponse from(Terminal terminal, Instant onlineAfter) {
        var condominio = terminal.getCondominio();
        var empresa = condominio.getEmpresa();
        Instant lastPing = terminal.getLastPing();
        boolean ativo = Boolean.TRUE.equals(terminal.getAtivo());
        return new PlataformaTerminalResponse(
                terminal.getIdTerminal(), terminal.getNome(), terminal.getCodigo(),
                empresa.getId(), empresa.getNomeFantasia(),
                condominio.getIdCondominio(), condominio.getNome(),
                ativo, terminal.getLifecycleState(), terminal.getStatus(), lastPing,
                ativo && lastPing != null && !lastPing.isBefore(onlineAfter),
                terminal.getVersaoSoftware());
    }
}

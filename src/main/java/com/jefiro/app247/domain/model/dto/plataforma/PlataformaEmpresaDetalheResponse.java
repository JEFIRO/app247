package com.jefiro.app247.domain.model.dto.plataforma;

import java.util.List;

public record PlataformaEmpresaDetalheResponse(
        PlataformaEmpresaResponse empresa,
        List<Condominio> condominios,
        List<PlataformaTerminalResponse> terminais
) {
    public record Condominio(String id, String nome, boolean ativo, long terminais) {}
}

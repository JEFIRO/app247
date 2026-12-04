package com.jefiro.app247.domain.model.dto.plataforma;

import java.math.BigDecimal;
import java.time.Instant;

/** Visão consolidada de todos os tenants para o dono da plataforma. */
public record PlataformaResumoResponse(
        Instant geradoEm,
        Empresas empresas,
        long condominiosAtivos,
        Terminais terminais,
        Usuarios usuarios,
        Vendas vendasHoje,
        Vendas vendas30Dias,
        long alertasAtivos
) {
    public record Empresas(long total, long ativas, long suspensas, long encerradas) {}

    public record Terminais(long ativos, long online, long offline) {}

    public record Usuarios(long total, long ativos) {}

    public record Vendas(long quantidade, BigDecimal faturamento) {}
}

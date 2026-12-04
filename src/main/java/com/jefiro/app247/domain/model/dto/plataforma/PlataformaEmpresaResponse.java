package com.jefiro.app247.domain.model.dto.plataforma;

import java.math.BigDecimal;
import java.time.Instant;

public record PlataformaEmpresaResponse(
        String id,
        String nomeFantasia,
        String razaoSocial,
        String cnpj,
        String email,
        String telefone,
        String cidade,
        String estado,
        boolean ativo,
        Instant encerradaEm,
        Instant dataCadastro,
        long condominios,
        long terminaisAtivos,
        long terminaisOnline,
        long usuarios,
        long vendas30Dias,
        BigDecimal faturamento30Dias
) {
}

package com.jefiro.app247.domain.model.dto.notafiscal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Lote recebido por NF-e e a validade dele. A quantidade é a recebida naquele lote (na unidade de venda);
 * o estoque central não é controlado por lote, então o saldo é o do produto inteiro.
 */
public record ValidadeLoteResponse(
        String loteId,
        String produtoId,
        String produtoNome,
        String numeroLote,
        LocalDate dataFabricacao,
        LocalDate dataValidade,
        long diasParaVencer,
        /** VENCIDO, VENCE_EM_BREVE (até 30 dias) ou NO_PRAZO. */
        String situacao,
        BigDecimal quantidadeRecebida,
        String unidadeMedida,
        BigDecimal saldoCentral,
        String notaFiscalId,
        String notaNumero,
        String fornecedor,
        Instant recebidoEm
) {}

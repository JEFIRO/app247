package com.jefiro.app247.domain.model.dto.estoque;

import com.jefiro.app247.domain.model.EstoqueEmpresa;

import java.math.BigDecimal;

public record EstoqueEmpresaResponse(
        String id,
        String produtoId,
        String produto,
        String codigoInterno,
        String codigoBarrasPrincipal,
        String categoria,
        String categoriaId,
        String unidadeMedida,
        BigDecimal quantidade,
        boolean ativo,
        String localizacao,
        BigDecimal capacidadePosicao,
        BigDecimal estoqueMinimo,
        boolean abaixoDoMinimo
) {
    public EstoqueEmpresaResponse(EstoqueEmpresa estoque, String localizacao, BigDecimal capacidadePosicao) {
        this(estoque.getId(), estoque.getProduto().getIdProduto(), estoque.getProduto().getNome(),
                estoque.getProduto().getCodigoInterno(), estoque.getProduto().getCodigo(),
                estoque.getProduto().getCategoriaNome(), estoque.getProduto().getCategoriaId(),
                estoque.getProduto().getUnidadeMedida().name(),
                estoque.getQuantidade(), Boolean.TRUE.equals(estoque.getAtivo()), localizacao, capacidadePosicao,
                estoque.getProduto().getEstoqueMinimoCentral(),
                estoque.getProduto().centralAbaixoDoMinimo(estoque.getQuantidade()));
    }
}

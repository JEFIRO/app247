package com.jefiro.app247.domain.model.dto.categoria;

import com.jefiro.app247.domain.model.CategoriaProduto;

import java.math.BigDecimal;

public record CategoriaProdutoResponse(String id, String nome, BigDecimal margemPercentual, boolean ativo,
                                       long totalProdutos) {
    public static CategoriaProdutoResponse from(CategoriaProduto c, long totalProdutos) {
        return new CategoriaProdutoResponse(c.getId(), c.getNome(), c.getMargemPercentual(), c.isAtivo(), totalProdutos);
    }
}

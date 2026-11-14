package com.jefiro.app247.domain.model.dto.categoria;

import java.util.List;

/** Categorias da Empresa e a regra de preço que vale para todas. */
public record CategoriasProdutoResponse(List<CategoriaProdutoResponse> categorias, boolean naoReduzirPreco) {}

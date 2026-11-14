package com.jefiro.app247.domain.model.dto.categoria;

import java.math.BigDecimal;

/** Campos nulos ficam como estão; {@code semMargem} apaga a margem. */
public record CategoriaProdutoRequest(String nome, BigDecimal margemPercentual, Boolean semMargem, Boolean ativo) {}

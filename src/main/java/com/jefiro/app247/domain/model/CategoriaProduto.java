package com.jefiro.app247.domain.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Categoria de produto cadastrada pela Empresa. A margem (percentual sobre o custo de uma unidade)
 * sugere o preço de venda na entrada por NF-e; sem margem, o preço fica a cargo de quem revisa a nota.
 */
@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "produto_categoria",
        uniqueConstraints = @UniqueConstraint(name = "uk_produto_categoria_empresa_nome", columnNames = {"empresa_id", "nome"}))
public class CategoriaProduto {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false) private Empresa empresa;
    @Column(nullable = false, length = 60) private String nome;
    @Column(name = "margem_percentual", precision = 7, scale = 2) private BigDecimal margemPercentual;
    @Column(nullable = false) private boolean ativo = true;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    public CategoriaProduto(Empresa empresa, String nome) {
        this.empresa = empresa;
        this.nome = nome;
    }

    @PrePersist void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}

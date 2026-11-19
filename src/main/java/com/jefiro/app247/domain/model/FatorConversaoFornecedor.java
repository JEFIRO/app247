package com.jefiro.app247.domain.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Quantas unidades de venda vêm em cada embalagem de um produto do fornecedor (ex.: CX de REF350 = 12). */
@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "fator_conversao_fornecedor", uniqueConstraints = @UniqueConstraint(name = "uk_fator_fornecedor",
        columnNames = {"empresa_id", "emitente_cnpj", "codigo_fornecedor", "unidade_comercial"}))
public class FatorConversaoFornecedor {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false) private Empresa empresa;
    @Column(name = "emitente_cnpj", nullable = false, length = 14) private String emitenteCnpj;
    @Column(name = "codigo_fornecedor", nullable = false, length = 60) private String codigoFornecedor;
    @Column(name = "unidade_comercial", nullable = false, length = 6) private String unidadeComercial;
    @Column(name = "fator_conversao", nullable = false, precision = 15, scale = 3) private BigDecimal fatorConversao;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}

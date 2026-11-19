package com.jefiro.app247.domain.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Lote de um item da NF-e: número, quantidade (na unidade da nota), fabricação e validade. */
@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "nota_fiscal_entrada_lote")
public class NotaFiscalEntradaLote {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false) private Empresa empresa;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false) private NotaFiscalEntradaItem item;
    @Column(name = "numero_lote", nullable = false, length = 20) private String numeroLote;
    @Column(precision = 15, scale = 3) private BigDecimal quantidade;
    @Column(name = "data_fabricacao") private LocalDate dataFabricacao;
    @Column(name = "data_validade") private LocalDate dataValidade;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    @PrePersist void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }
}

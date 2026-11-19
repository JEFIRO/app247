package com.jefiro.app247.domain.model;

import com.jefiro.app247.domain.model.enum_type.NotaFiscalItemAcao;
import com.jefiro.app247.domain.model.enum_type.NotaFiscalItemStatus;
import com.jefiro.app247.domain.model.enum_type.UnidadeMedida;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "nota_fiscal_entrada_item", uniqueConstraints =
        @UniqueConstraint(name = "uk_nota_fiscal_item_numero", columnNames = {"nota_id", "numero_item"}))
public class NotaFiscalEntradaItem {
    /** Unidades de embalagem em que a quantidade da nota raramente é a de venda. */
    private static final Set<String> EMBALAGENS = Set.of("CX", "CXA", "FD", "FDO", "FARDO", "PCT", "PAC",
            "PACOTE", "DZ", "DZA", "KIT", "EMB", "DP", "BD", "BDJ", "SC", "SACO");
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false) private Empresa empresa;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "nota_id", nullable = false) private NotaFiscalEntrada nota;
    @Column(name = "numero_item", nullable = false) private int numeroItem;
    @Column(name = "codigo_fornecedor", nullable = false, length = 60) private String codigoFornecedor;
    @Column(length = 14) private String ean;
    @Column(nullable = false, length = 180) private String descricao;
    @Column(length = 8) private String ncm;
    @Column(length = 7) private String cest;
    @Column(length = 4) private String cfop;
    @Column(name = "unidade_comercial", nullable = false, length = 6) private String unidadeComercial;
    @Column(nullable = false, precision = 15, scale = 4) private BigDecimal quantidade;
    @Column(name = "valor_unitario", nullable = false, precision = 21, scale = 10) private BigDecimal valorUnitario;
    @Column(name = "valor_total", nullable = false, precision = 15, scale = 2) private BigDecimal valorTotal;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private NotaFiscalItemAcao acao;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "produto_id") private Produto produto;
    @Column(name = "nome_produto", length = 180) private String nomeProduto;
    @Column(name = "preco_venda", precision = 15, scale = 6) private BigDecimal precoVenda;
    /** Preço do produto do catálogo quando a nota chegou (itens vinculados). */
    @Column(name = "preco_atual", precision = 15, scale = 6) private BigDecimal precoAtual;
    /** O preço veio da margem da categoria: recalcula se a categoria ou a embalagem mudar. */
    @Column(name = "preco_automatico", nullable = false) private boolean precoAutomatico;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "categoria_id") private CategoriaProduto categoria;
    @Enumerated(EnumType.STRING) @Column(name = "unidade_medida", nullable = false, length = 20)
    private UnidadeMedida unidadeMedida;
    @Column(name = "fator_conversao", nullable = false, precision = 15, scale = 3)
    private BigDecimal fatorConversao = BigDecimal.ONE.setScale(3);
    /** Unidades por embalagem informadas na revisão ou lembradas de uma nota anterior do fornecedor. */
    @Column(name = "fator_confirmado", nullable = false) private boolean fatorConfirmado;
    /** O fator veio da última nota deste fornecedor com o mesmo produto. */
    @Column(name = "fator_lembrado", nullable = false) private boolean fatorLembrado;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) private NotaFiscalItemStatus status;
    @Column(length = 500) private String mensagem;
    /** Lotes informados pelo fornecedor (grupo rastro), da validade mais próxima para a mais distante. */
    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("dataValidade ASC")
    private List<NotaFiscalEntradaLote> lotes = new ArrayList<>();
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    /** Quantidade que entra no estoque, na unidade de venda (ex.: 2 CX × 12 = 24 UN). */
    public BigDecimal getQuantidadeEntrada() {
        return quantidade.multiply(fatorConversao).setScale(3, RoundingMode.HALF_UP);
    }

    /** Custo de uma unidade de venda, para comparar com o preço. */
    public BigDecimal getCustoUnitarioVenda() {
        BigDecimal entrada = getQuantidadeEntrada();
        if (entrada.signum() == 0) return BigDecimal.ZERO;
        return valorTotal.divide(entrada, 4, RoundingMode.HALF_UP);
    }

    /** Nota em caixa, fardo, pacote... */
    public boolean isEmbalagem() {
        return unidadeComercial != null && EMBALAGENS.contains(unidadeComercial);
    }

    /** Em embalagem e ainda sem as unidades por embalagem: o custo da unidade não é confiável. */
    public boolean isAguardandoFator() {
        return isEmbalagem() && !fatorConfirmado && fatorConversao.compareTo(BigDecimal.ONE) == 0;
    }

    @PrePersist void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}

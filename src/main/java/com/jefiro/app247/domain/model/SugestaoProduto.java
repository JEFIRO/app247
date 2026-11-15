package com.jefiro.app247.domain.model;

import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.StatusSugestaoProduto;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "sugestao_produto")
public class SugestaoProduto {
    @Id @GeneratedValue(strategy = GenerationType.UUID) @Column(name = "id", length = 36) private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "empresa_id") private Empresa empresa;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "condominio_id") private Condominio condominio;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id") private User user;
    @Column(nullable = false, length = 120) private String nome;
    @Column(name = "nome_normalizado", nullable = false, length = 120) private String nomeNormalizado;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private StatusSugestaoProduto status = StatusSugestaoProduto.PENDENTE;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void create() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate void update() {
        updatedAt = Instant.now();
    }
}

package com.jefiro.app247.domain.model.appclient;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Código fixo de entrada de um Condomínio no App Cliente (QR na loja e link no grupo). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "condominio_link_entrada", uniqueConstraints = {
        @UniqueConstraint(name = "uk_condominio_link_entrada_condominio", columnNames = "condominio_id"),
        @UniqueConstraint(name = "uk_condominio_link_entrada_codigo", columnNames = "codigo")
})
public class CondominioLinkEntrada {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false, updatable = false)
    private Empresa empresa;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "condominio_id", nullable = false, updatable = false)
    private Condominio condominio;

    @Column(name = "codigo", nullable = false, length = 16)
    private String codigo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "gerado_por_user_id", nullable = false)
    private User geradoPor;

    @Column(name = "gerado_em", nullable = false)
    private Instant geradoEm;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
    }
}

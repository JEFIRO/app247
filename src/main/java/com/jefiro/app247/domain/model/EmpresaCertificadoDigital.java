package com.jefiro.app247.domain.model;

import com.jefiro.app247.domain.model.auth.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Certificado A1 da Empresa. O .pfx e a senha só existem cifrados; ver {@code CertificadoCifra}. */
@Getter @Setter @NoArgsConstructor
@Entity @Table(name = "empresa_certificado_digital")
public class EmpresaCertificadoDigital {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "char(36)", length = 36, nullable = false)
    private String id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "empresa_id", nullable = false, unique = true) private Empresa empresa;
    @Column(nullable = false, length = 255) private String titular;
    @Column(nullable = false, length = 14) private String cnpj;
    @Column(name = "valido_de", nullable = false) private Instant validoDe;
    @Column(name = "valido_ate", nullable = false) private Instant validoAte;
    @Lob @Basic(fetch = FetchType.LAZY)
    @Column(name = "pfx_cifrado", nullable = false, columnDefinition = "longblob") private byte[] pfxCifrado;
    @Column(name = "senha_cifrada", nullable = false, length = 512) private byte[] senhaCifrada;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "created_by") private User createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }
}

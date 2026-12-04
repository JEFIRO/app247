package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.ConviteEquipe;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConviteEquipeRepository extends JpaRepository<ConviteEquipe, String> {
    @EntityGraph(attributePaths = {"empresa"})
    Optional<ConviteEquipe> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConviteEquipe c join fetch c.empresa where c.tokenHash = :tokenHash")
    Optional<ConviteEquipe> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    Optional<ConviteEquipe> findByIdAndEmpresaId(String id, String empresaId);

    @Query("""
            select c from ConviteEquipe c
            where c.empresa.id = :empresaId
              and c.acceptedAt is null and c.revokedAt is null and c.expiresAt > :now
            order by c.createdAt desc
            """)
    List<ConviteEquipe> findPendentes(@Param("empresaId") String empresaId, @Param("now") Instant now);

    @Query("""
            select c from ConviteEquipe c
            where c.empresa.id = :empresaId and lower(c.email) = lower(:email)
              and c.acceptedAt is null and c.revokedAt is null and c.expiresAt > :now
            """)
    List<ConviteEquipe> findPendentesPorEmail(@Param("empresaId") String empresaId,
                                              @Param("email") String email,
                                              @Param("now") Instant now);
}

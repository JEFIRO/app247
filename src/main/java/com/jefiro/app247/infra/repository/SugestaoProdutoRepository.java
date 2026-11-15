package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.SugestaoProduto;
import com.jefiro.app247.domain.model.dto.sugestao.SugestaoProdutoContracts.SugestaoGrupoResponse;
import com.jefiro.app247.domain.model.enum_type.StatusSugestaoProduto;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SugestaoProdutoRepository extends JpaRepository<SugestaoProduto, String> {

    boolean existsByUserIdUserAndCondominioIdCondominioAndNomeNormalizado(
            String userId, String condominioId, String nomeNormalizado);

    long countByUserIdUserAndCreatedAtAfter(String userId, Instant since);

    /** Status atual do grupo, para que uma sugestão nova herde a decisão já tomada pelo operador. */
    Optional<SugestaoProduto> findFirstByEmpresaIdAndCondominioIdCondominioAndNomeNormalizadoOrderByUpdatedAtDesc(
            String empresaId, String condominioId, String nomeNormalizado);

    @Query("""
            select new com.jefiro.app247.domain.model.dto.sugestao.SugestaoProdutoContracts$SugestaoGrupoResponse(
                   s.condominio.idCondominio, s.condominio.nome, s.nomeNormalizado, max(s.nome),
                   count(distinct s.user.idUser), max(s.createdAt), s.status)
              from SugestaoProduto s
             where s.empresa.id = :empresaId
               and (:condominioId is null or s.condominio.idCondominio = :condominioId)
               and (:status is null or s.status = :status)
             group by s.condominio.idCondominio, s.condominio.nome, s.nomeNormalizado, s.status
             order by count(distinct s.user.idUser) desc, max(s.createdAt) desc
            """)
    List<SugestaoGrupoResponse> findGrupos(@Param("empresaId") String empresaId,
                                           @Param("condominioId") String condominioId,
                                           @Param("status") StatusSugestaoProduto status,
                                           Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update SugestaoProduto s
               set s.status = :status, s.updatedAt = :agora
             where s.empresa.id = :empresaId
               and s.condominio.idCondominio = :condominioId
               and s.nomeNormalizado = :nomeNormalizado
            """)
    int updateStatusGrupo(@Param("empresaId") String empresaId,
                          @Param("condominioId") String condominioId,
                          @Param("nomeNormalizado") String nomeNormalizado,
                          @Param("status") StatusSugestaoProduto status,
                          @Param("agora") Instant agora);
}

package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.Empresa;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;

public interface EmpresaRepository extends JpaRepository<Empresa,String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Empresa e where e.id=:id")
    Optional<Empresa> findByIdForUpdate(@Param("id") String id);

    /** Cobranças convivem entre si, mas excluem quem encerra a Empresa ou desvincula a conta. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select e from Empresa e where e.id=:id")
    Optional<Empresa> findByIdForShare(@Param("id") String id);

    // --- Painel da plataforma (cross-tenant; usar somente em infra.service.plataforma) ---

    @Query(value = """
            select e from Empresa e
            where (:busca is null
                   or lower(e.nomeFantasia) like :busca
                   or lower(e.razaoSocial) like :busca
                   or e.cnpj like :busca
                   or lower(e.email) like :busca)
              and (:ativo is null or e.ativo = :ativo)
            """,
            countQuery = """
            select count(e) from Empresa e
            where (:busca is null
                   or lower(e.nomeFantasia) like :busca
                   or lower(e.razaoSocial) like :busca
                   or e.cnpj like :busca
                   or lower(e.email) like :busca)
              and (:ativo is null or e.ativo = :ativo)
            """)
    org.springframework.data.domain.Page<Empresa> buscarParaPlataforma(
            @Param("busca") String busca, @Param("ativo") Boolean ativo,
            org.springframework.data.domain.Pageable pageable);

    long countByAtivoTrue();

    long countByEncerradaEmIsNotNull();
}

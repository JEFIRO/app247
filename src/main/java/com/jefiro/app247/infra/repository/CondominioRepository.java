package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.Condominio;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CondominioRepository extends JpaRepository<Condominio, String> {
    List<Condominio> findAllByEmpresaIdOrderByNome(String empresaId);

    Optional<Condominio> findByIdCondominioAndEmpresaId(String condominioId, String empresaId);

    boolean existsByEmpresaIdAndAtivoTrue(String empresaId);

    // --- Painel da plataforma (cross-tenant) ---

    long countByAtivoTrue();

    @org.springframework.data.jpa.repository.Query("""
            select c.empresa.id as empresaId, count(c) as total
            from Condominio c
            where c.empresa.id in :empresaIds
            group by c.empresa.id
            """)
    List<PlataformaContagem.PorEmpresa> contarPorEmpresa(
            @org.springframework.data.repository.query.Param("empresaIds") java.util.Collection<String> empresaIds);

    @org.springframework.data.jpa.repository.Query("""
            select c.idCondominio as condominioId, count(t) as total
            from terminal t join t.condominio c
            where c.empresa.id = :empresaId
            group by c.idCondominio
            """)
    List<PlataformaContagem.PorCondominio> contarTerminaisPorCondominio(
            @org.springframework.data.repository.query.Param("empresaId") String empresaId);
}

package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.appclient.CondominioLinkEntrada;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CondominioLinkEntradaRepository extends JpaRepository<CondominioLinkEntrada, String> {
    @Query("""
            select l from CondominioLinkEntrada l
            where l.condominio.idCondominio=:condominioId and l.empresa.id=:empresaId
            """)
    Optional<CondominioLinkEntrada> findByCondominioAndEmpresa(@Param("condominioId") String condominioId,
                                                              @Param("empresaId") String empresaId);

    @Query("""
            select l from CondominioLinkEntrada l
            join fetch l.empresa
            join fetch l.condominio
            where l.codigo=:codigo
            """)
    Optional<CondominioLinkEntrada> findByCodigo(@Param("codigo") String codigo);
}

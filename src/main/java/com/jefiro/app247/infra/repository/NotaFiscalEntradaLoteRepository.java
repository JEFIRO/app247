package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.NotaFiscalEntradaLote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface NotaFiscalEntradaLoteRepository extends JpaRepository<NotaFiscalEntradaLote, String> {

    /** Lotes de NF-e já lançadas no estoque, de produtos ativos, com validade no intervalo. */
    @Query("""
            select l from NotaFiscalEntradaLote l
              join fetch l.item i
              join fetch i.nota n
              join fetch i.produto p
            where l.empresa.id = :empresaId
              and n.status = com.jefiro.app247.domain.model.enum_type.NotaFiscalEntradaStatus.CONCLUIDA
              and p.ativo = true
              and l.dataValidade between :desde and :ate
            order by l.dataValidade asc, p.nome asc
            """)
    List<NotaFiscalEntradaLote> validades(@Param("empresaId") String empresaId,
                                          @Param("desde") LocalDate desde,
                                          @Param("ate") LocalDate ate);
}

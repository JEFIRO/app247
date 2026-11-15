package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.MovimentacaoEstoque;
import com.jefiro.app247.domain.model.enum_type.TipoMovimentacaoEstoque;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MovimentacaoEstoqueRepository extends JpaRepository<MovimentacaoEstoque, String> {
    boolean existsByChaveIdempotencia(String chave);
    List<MovimentacaoEstoque> findAllByEstoqueCondominioIdCondominioAndEstoqueCondominioEmpresaIdOrderByCreatedAtDesc(
            String condominioId, String empresaId);
    List<MovimentacaoEstoque> findAllByEstoqueEmpresaEmpresaIdOrderByCreatedAtDesc(String empresaId);

    /** Trilha do estoque central em páginas, da mais recente para a mais antiga. */
    @EntityGraph(attributePaths = {"estoqueEmpresa.produto", "createdBy"})
    @Query(value = """
            select m from MovimentacaoEstoque m
            where m.estoqueEmpresa.empresa.id=:empresaId
              and (:produtoId is null or m.estoqueEmpresa.produto.idProduto=:produtoId)
              and m.tipo in :tipos
            order by m.createdAt desc, m.id desc
            """,
            countQuery = """
            select count(m) from MovimentacaoEstoque m
            where m.estoqueEmpresa.empresa.id=:empresaId
              and (:produtoId is null or m.estoqueEmpresa.produto.idProduto=:produtoId)
              and m.tipo in :tipos
            """)
    Page<MovimentacaoEstoque> pesquisarDaEmpresa(@Param("empresaId") String empresaId,
                                                 @Param("produtoId") String produtoId,
                                                 @Param("tipos") Collection<TipoMovimentacaoEstoque> tipos,
                                                 Pageable pageable);

    /** Trilha do mercado de um Condomínio em páginas, da mais recente para a mais antiga. */
    @EntityGraph(attributePaths = {"estoque.produto", "estoque.condominio", "createdBy"})
    @Query(value = """
            select m from MovimentacaoEstoque m
            where m.estoque.condominio.idCondominio=:condominioId
              and m.estoque.condominio.empresa.id=:empresaId
              and (:produtoId is null or m.estoque.produto.idProduto=:produtoId)
              and m.tipo in :tipos
            order by m.createdAt desc, m.id desc
            """,
            countQuery = """
            select count(m) from MovimentacaoEstoque m
            where m.estoque.condominio.idCondominio=:condominioId
              and m.estoque.condominio.empresa.id=:empresaId
              and (:produtoId is null or m.estoque.produto.idProduto=:produtoId)
              and m.tipo in :tipos
            """)
    Page<MovimentacaoEstoque> pesquisarDoCondominio(@Param("condominioId") String condominioId,
                                                    @Param("empresaId") String empresaId,
                                                    @Param("produtoId") String produtoId,
                                                    @Param("tipos") Collection<TipoMovimentacaoEstoque> tipos,
                                                    Pageable pageable);

    List<MovimentacaoEstoque> findAllByTransferenciaIdOrderByCreatedAtAsc(String transferenciaId);
    List<MovimentacaoEstoque> findAllByInventarioIdOrderByCreatedAtAsc(String inventarioId);
}

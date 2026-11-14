package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.CategoriaProduto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CategoriaProdutoRepository extends JpaRepository<CategoriaProduto, String> {
    List<CategoriaProduto> findByEmpresaIdOrderByNomeAsc(String empresaId);

    Optional<CategoriaProduto> findByIdAndEmpresaId(String id, String empresaId);

    Optional<CategoriaProduto> findFirstByEmpresaIdAndNomeIgnoreCase(String empresaId, String nome);

    boolean existsByEmpresaId(String empresaId);

    @Query("select p.categoria.id, count(p) from Produto p where p.empresa.id = :empresaId group by p.categoria.id")
    List<Object[]> contarProdutos(@Param("empresaId") String empresaId);

    @Query("select count(p) from Produto p where p.categoria.id = :categoriaId")
    long contarProdutosDaCategoria(@Param("categoriaId") String categoriaId);
}

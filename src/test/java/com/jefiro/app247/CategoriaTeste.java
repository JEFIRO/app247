package com.jefiro.app247;

import com.jefiro.app247.domain.model.CategoriaProduto;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.infra.repository.CategoriaProdutoRepository;
import jakarta.persistence.EntityManager;

/** Categoria de produto da Empresa para montar cenários de teste. */
public final class CategoriaTeste {
    private CategoriaTeste() {}

    /** Como em produção, a Empresa já tem as cinco categorias iniciais antes da primeira própria. */
    public static CategoriaProduto de(CategoriaProdutoRepository repository, Empresa empresa, String nome) {
        if (!repository.existsByEmpresaId(empresa.getId())) {
            for (String padrao : com.jefiro.app247.infra.service.CategoriaProdutoService.PADRAO) {
                repository.save(new CategoriaProduto(empresa, padrao));
            }
            repository.flush();
        }
        return repository.findFirstByEmpresaIdAndNomeIgnoreCase(empresa.getId(), nome)
                .orElseGet(() -> repository.saveAndFlush(new CategoriaProduto(empresa, nome)));
    }

    public static CategoriaProduto de(EntityManager em, Empresa empresa, String nome) {
        var existente = em.createQuery("select c from CategoriaProduto c where c.empresa = :e and c.nome = :n",
                        CategoriaProduto.class).setParameter("e", empresa).setParameter("n", nome)
                .getResultStream().findFirst();
        if (existente.isPresent()) return existente.get();
        CategoriaProduto categoria = new CategoriaProduto(empresa, nome);
        em.persist(categoria);
        return categoria;
    }
}

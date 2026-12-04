package com.jefiro.app247.infra.repository;


import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.OrderDTO;
import com.jefiro.app247.infra.security.SecurityIdentity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.security.core.userdetails.UserDetails;

import jakarta.persistence.LockModeType;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByEmail(String email);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"empresa", "condominio"})
    @Query("select u from User u where u.idUser=:userId")
    Optional<User> findByIdWithTenant(@Param("userId") String userId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"empresa", "condominio"})
    Optional<User> findByIdUserAndEmpresaId(String userId, String empresaId);

    boolean existsByEmailIgnoreCase(String email);

    UserDetails findByCpf(String cpf);

    @Query("""
            select new com.jefiro.app247.infra.security.SecurityIdentity(
                u, e.id, u.ativo, e.ativo, e.encerradaEm
            )
            from User u
            left join u.empresa e
            where u.cpf = :cpf
            """)
    Optional<SecurityIdentity> findSecurityIdentityByCpf(@Param("cpf") String cpf);

    @Query("SELECT u FROM User u WHERE u.cpf = :cpf")
    Optional<User> getByCpf(@Param("cpf") String cpf);

    boolean existsByCpf(String cpf);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u left join fetch u.empresa left join fetch u.condominio where u.idUser=:userId")
    Optional<User> findByIdForUpdate(@Param("userId") String userId);

  @Query("""
    SELECT new com.jefiro.app247.domain.model.dto.OrderDTO(
        o.idOrder,
        o.status,
        o.subtotal,
        o.desconto,
        o.totalCobrado,
        o.createdAt
    )
    FROM Order o
    WHERE o.user.idUser = :userId
""")
Page<OrderDTO> findOrdersByUserId(@Param("userId") String userId, Pageable pageable);

    /** Só a coluna de último acesso: o login não deve regravar o resto do usuário. */
    @org.springframework.transaction.annotation.Transactional
    @Modifying
    @Query("update User u set u.ultimoLogin=:em where u.idUser=:userId")
    int registrarLogin(@Param("userId") String userId, @Param("em") java.time.Instant em);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.ativo=false where u.empresa.id=:empresaId")
    int deactivateAllByEmpresaId(@Param("empresaId") String empresaId);

    // --- Painel da plataforma (cross-tenant) ---

    long countByAtivoTrue();

    @Query("""
            select u.empresa.id as empresaId, count(u) as total
            from User u
            where u.empresa.id in :empresaIds
            group by u.empresa.id
            """)
    java.util.List<com.jefiro.app247.infra.repository.PlataformaContagem.PorEmpresa> contarPorEmpresa(
            @Param("empresaIds") java.util.Collection<String> empresaIds);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"empresa"})
    @Query(value = """
            select u from User u
            where (:empresaId is null or u.empresa.id = :empresaId)
              and (:busca is null
                   or lower(u.nome) like :busca
                   or lower(u.sobrenome) like :busca
                   or lower(u.email) like :busca
                   or u.cpf like :busca)
            """,
            countQuery = """
            select count(u) from User u
            where (:empresaId is null or u.empresa.id = :empresaId)
              and (:busca is null
                   or lower(u.nome) like :busca
                   or lower(u.sobrenome) like :busca
                   or lower(u.email) like :busca
                   or u.cpf like :busca)
            """)
    Page<User> buscarParaPlataforma(@Param("empresaId") String empresaId, @Param("busca") String busca,
                                    Pageable pageable);

    // --- Equipe da Empresa (ADMIN/GERENTE) ---

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"empresa"})
    java.util.List<User> findAllByEmpresaIdAndRoleInOrderByNome(
            String empresaId, java.util.Collection<com.jefiro.app247.domain.model.auth.RoleUser> roles);

    long countByEmpresaIdAndRoleAndAtivoTrue(String empresaId, com.jefiro.app247.domain.model.auth.RoleUser role);
}

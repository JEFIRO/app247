package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.FatorConversaoFornecedor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FatorConversaoFornecedorRepository extends JpaRepository<FatorConversaoFornecedor, String> {
    Optional<FatorConversaoFornecedor> findByEmpresaIdAndEmitenteCnpjAndCodigoFornecedorAndUnidadeComercial(
            String empresaId, String emitenteCnpj, String codigoFornecedor, String unidadeComercial);
}

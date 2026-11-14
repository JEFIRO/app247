package com.jefiro.app247.infra.repository;

import com.jefiro.app247.domain.model.EmpresaCertificadoDigital;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EmpresaCertificadoDigitalRepository extends JpaRepository<EmpresaCertificadoDigital, String> {
    Optional<EmpresaCertificadoDigital> findByEmpresaId(String empresaId);
}

package com.jefiro.app247.domain.model.dto.notafiscal;

import java.time.Instant;

/** Situação do certificado A1 da Empresa. Nunca devolve o arquivo nem a senha. */
public record CertificadoDigitalResponse(
        boolean cadastrado,
        boolean servidorConfigurado,
        String titular,
        String cnpj,
        Instant validoDe,
        Instant validoAte,
        boolean vencido,
        Instant atualizadoEm
) {}

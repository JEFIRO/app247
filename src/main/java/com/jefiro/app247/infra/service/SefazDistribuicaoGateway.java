package com.jefiro.app247.infra.service;

import com.jefiro.app247.infra.validation.DocumentoBr;
import com.jefiro.app247.domain.model.Empresa;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Busca o XML na SEFAZ (Ambiente Nacional) com o certificado A1 cadastrado pela Empresa. */
@Component
public class SefazDistribuicaoGateway implements NfeDistribuicaoGateway {
    private final CertificadoDigitalService certificados;
    private final SefazNfeClient client;

    public SefazDistribuicaoGateway(CertificadoDigitalService certificados, SefazNfeClient client) {
        this.certificados = certificados;
        this.client = client;
    }

    @Override
    public boolean disponivel(Empresa empresa) {
        return certificados.disponivel(empresa.getId());
    }

    @Override
    public Optional<byte[]> baixarXml(Empresa empresa, String chave) {
        CertificadoA1 certificado = certificados.carregar(empresa.getId())
                .orElseThrow(() -> new IllegalStateException("Cadastre o certificado digital A1 da Empresa para buscar na SEFAZ"));
        String cnpj = DocumentoBr.normalizar(empresa.getCnpj());
        if (cnpj.length() != 14) throw new IllegalStateException("Cadastre o CNPJ da Empresa para buscar na SEFAZ");
        return client.baixarProcNFe(certificado, cnpj, empresa.getEstado(), chave);
    }
}

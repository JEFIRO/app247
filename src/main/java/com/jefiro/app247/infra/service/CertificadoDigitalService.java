package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.EmpresaCertificadoDigital;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.notafiscal.CertificadoDigitalResponse;
import com.jefiro.app247.infra.repository.EmpresaCertificadoDigitalRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Cadastro do certificado A1 da Empresa, usado para buscar NF-e na SEFAZ. */
@Service
public class CertificadoDigitalService {
    private static final long MAX_PFX_BYTES = 100 * 1024;

    private final EmpresaCertificadoDigitalRepository repository;
    private final EmpresaRepository empresaRepository;
    private final CertificadoCifra cifra;
    private final AuditLogService auditLogService;

    public CertificadoDigitalService(EmpresaCertificadoDigitalRepository repository,
                                     EmpresaRepository empresaRepository, CertificadoCifra cifra,
                                     AuditLogService auditLogService) {
        this.repository = repository;
        this.empresaRepository = empresaRepository;
        this.cifra = cifra;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public CertificadoDigitalResponse situacao() {
        return resposta(repository.findByEmpresaId(EmpresaContext.require()).orElse(null));
    }

    @Transactional
    public CertificadoDigitalResponse salvar(MultipartFile file, String senha) throws IOException {
        User admin = exigirAdmin();
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Selecione o arquivo .pfx do certificado");
        if (file.getSize() > MAX_PFX_BYTES) throw new IllegalArgumentException("O arquivo do certificado excede 100 KB");
        String nome = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!nome.endsWith(".pfx") && !nome.endsWith(".p12")) {
            throw new IllegalArgumentException("Envie o certificado A1 no formato .pfx ou .p12");
        }
        if (senha == null || senha.isEmpty()) throw new IllegalArgumentException("Informe a senha do certificado");
        if (!cifra.configurada()) {
            throw new IllegalStateException("Certificado digital indisponível: configure CERTIFICADO_DIGITAL_KEY no servidor");
        }
        byte[] pfx = file.getBytes();
        CertificadoA1 certificado = CertificadoA1.abrir(pfx, senha);
        if (certificado.vencido()) throw new IllegalArgumentException("Este certificado está vencido");
        Empresa empresa = empresaRepository.findById(admin.getEmpresa().getId())
                .orElseThrow(() -> new NoSuchElementException("Empresa não encontrada"));
        String cnpjEmpresa = digitos(empresa.getCnpj());
        // A raiz (8 dígitos) basta: o e-CNPJ da matriz atende as filiais na SEFAZ.
        if (cnpjEmpresa.length() != 14 || !certificado.cnpj().startsWith(cnpjEmpresa.substring(0, 8))) {
            throw new IllegalArgumentException("O certificado é de outro CNPJ (" + certificado.cnpj() + ")");
        }

        EmpresaCertificadoDigital registro = repository.findByEmpresaId(empresa.getId())
                .orElseGet(EmpresaCertificadoDigital::new);
        boolean substituiu = registro.getId() != null;
        registro.setEmpresa(empresa);
        registro.setTitular(limitar(certificado.titular(), 255));
        registro.setCnpj(certificado.cnpj());
        registro.setValidoDe(certificado.validoDe());
        registro.setValidoAte(certificado.validoAte());
        registro.setPfxCifrado(cifra.cifrar(pfx));
        registro.setSenhaCifrada(cifra.cifrar(senha.getBytes(StandardCharsets.UTF_8)));
        registro.setCreatedBy(admin);
        registro = repository.saveAndFlush(registro);
        auditLogService.record(empresa, substituiu ? "CERTIFICADO_DIGITAL_SUBSTITUIDO" : "CERTIFICADO_DIGITAL_CADASTRADO",
                "EmpresaCertificadoDigital", registro.getId(), null,
                Map.of("cnpj", registro.getCnpj(), "validoAte", registro.getValidoAte().toString()), Map.of());
        return resposta(registro);
    }

    @Transactional
    public CertificadoDigitalResponse remover() {
        User admin = exigirAdmin();
        repository.findByEmpresaId(admin.getEmpresa().getId()).ifPresent(registro -> {
            repository.delete(registro);
            auditLogService.record(registro.getEmpresa(), "CERTIFICADO_DIGITAL_REMOVIDO", "EmpresaCertificadoDigital",
                    registro.getId(), Map.of("cnpj", registro.getCnpj()), null, Map.of());
        });
        return resposta(null);
    }

    /** Disponível para a SEFAZ: servidor com chave configurada e certificado cadastrado e válido. */
    @Transactional(readOnly = true)
    public boolean disponivel(String empresaId) {
        return cifra.configurada() && repository.findByEmpresaId(empresaId)
                .map(r -> Instant.now().isBefore(r.getValidoAte())).orElse(false);
    }

    @Transactional(readOnly = true)
    public Optional<CertificadoA1> carregar(String empresaId) {
        if (!cifra.configurada()) return Optional.empty();
        return repository.findByEmpresaId(empresaId).map(r -> CertificadoA1.abrir(
                cifra.decifrar(r.getPfxCifrado()),
                new String(cifra.decifrar(r.getSenhaCifrada()), StandardCharsets.UTF_8)));
    }

    private CertificadoDigitalResponse resposta(EmpresaCertificadoDigital r) {
        if (r == null) {
            return new CertificadoDigitalResponse(false, cifra.configurada(), null, null, null, null, false, null);
        }
        return new CertificadoDigitalResponse(true, cifra.configurada(), r.getTitular(), r.getCnpj(), r.getValidoDe(),
                r.getValidoAte(), Instant.now().isAfter(r.getValidoAte()), r.getUpdatedAt());
    }

    private User exigirAdmin() {
        String empresaId = EmpresaContext.require();
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user && user.getRole() == RoleUser.ADMIN
                && user.getEmpresa() != null && empresaId.equals(user.getEmpresa().getId())) return user;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Só o administrador da Empresa gerencia o certificado digital");
    }

    private static String digitos(String valor) { return valor == null ? "" : valor.replaceAll("\\D", ""); }

    private static String limitar(String valor, int max) { return valor.length() <= max ? valor : valor.substring(0, max); }
}

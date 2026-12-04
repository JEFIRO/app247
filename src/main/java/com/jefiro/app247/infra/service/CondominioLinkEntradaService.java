package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.appclient.CondominioLinkEntrada;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.appclient.CondominioLinkContracts.LinkEntradaPreviewResponse;
import com.jefiro.app247.domain.model.dto.appclient.CondominioLinkContracts.LinkEntradaResponse;
import com.jefiro.app247.domain.model.dto.appclient.TenantLinkContracts.ConsumeInvitationResponse;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.repository.CondominioLinkEntradaRepository;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

/**
 * Link fixo de entrada do App Cliente: um código por Condomínio, sem validade, para o QR na
 * parede da loja e o link no grupo do condomínio.
 *
 * <p>Diferente do convite individual ({@link TenantLinkService}), o código é público: ele só
 * registra a qual Condomínio a conta pertence. Não marca o CPF como verificado nem reivindica
 * compras anteriores feitas só com CPF.
 */
@Service
public class CondominioLinkEntradaService {
    /** Sem 0/O, 1/I/L, para ler e digitar sem confusão. 12 posições ≈ 59 bits. */
    private static final String ALFABETO = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int TAMANHO = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CondominioLinkEntradaRepository links;
    private final CondominioRepository condominios;
    private final UserRepository users;
    private final TokenService tokens;
    private final String baseUrl;

    public CondominioLinkEntradaService(CondominioLinkEntradaRepository links,
                                        CondominioRepository condominios,
                                        UserRepository users,
                                        TokenService tokens,
                                        @Value("${app247.app-cliente.link-entrada-url:${APP_CLIENTE_LINK_ENTRADA_URL:}}")
                                        String baseUrl) {
        this.links = links;
        this.condominios = condominios;
        this.users = users;
        this.tokens = tokens;
        String limpo = baseUrl == null ? "" : baseUrl.trim();
        while (limpo.endsWith("/")) limpo = limpo.substring(0, limpo.length() - 1);
        this.baseUrl = limpo;
    }

    /** Devolve o link do Condomínio, criando-o no primeiro acesso. */
    @Transactional
    public LinkEntradaResponse obter(String condominioId) {
        Gestao gestao = gestao(condominioId);
        CondominioLinkEntrada link = links.findByCondominioAndEmpresa(condominioId, gestao.empresaId())
                .orElseGet(() -> criar(gestao));
        return response(link);
    }

    /** Troca o código: o QR e o link anteriores deixam de funcionar. */
    @Transactional
    public LinkEntradaResponse regenerar(String condominioId) {
        Gestao gestao = gestao(condominioId);
        CondominioLinkEntrada link = links.findByCondominioAndEmpresa(condominioId, gestao.empresaId())
                .orElse(null);
        if (link == null) return response(criar(gestao));
        link.setCodigo(novoCodigoLivre());
        link.setGeradoPor(gestao.gestor());
        link.setGeradoEm(Instant.now());
        links.saveAndFlush(link);
        return response(link);
    }

    @Transactional(readOnly = true)
    public LinkEntradaPreviewResponse preview(String codigo) {
        User user = autenticado();
        CondominioLinkEntrada link = linkValido(codigo);
        return new LinkEntradaPreviewResponse(link.getCodigo(), link.getEmpresa().getNomeFantasia(),
                link.getCondominio().getNome(), vinculoAtual(user, link));
    }

    @Transactional
    public ConsumeInvitationResponse entrar(String codigo) {
        User principal = autenticado();
        User user = users.findByIdForUpdate(principal.getIdUser())
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.UNAUTHORIZED,
                        "AUTH_REQUIRED", "Usuário autenticado não encontrado"));
        CondominioLinkEntrada link = linkValido(codigo);

        switch (vinculoAtual(user, link)) {
            case "ESTE_CONDOMINIO" -> {
                return response(user);
            }
            case "OUTRO_CONDOMINIO" -> throw new ApiBusinessException(HttpStatus.CONFLICT,
                    "TENANT_LINK_ALREADY_EXISTS", "A conta já pertence a outro condomínio");
            default -> {
                user.setEmpresa(link.getEmpresa());
                user.setCondominio(link.getCondominio());
                users.saveAndFlush(user);
                return response(user);
            }
        }
    }

    private CondominioLinkEntrada criar(Gestao gestao) {
        CondominioLinkEntrada link = new CondominioLinkEntrada();
        link.setEmpresa(gestao.gestor().getEmpresa());
        link.setCondominio(gestao.condominio());
        link.setCodigo(novoCodigoLivre());
        link.setGeradoPor(gestao.gestor());
        link.setGeradoEm(Instant.now());
        try {
            return links.saveAndFlush(link);
        } catch (DataIntegrityViolationException concorrente) {
            // Outro gestor criou o link do mesmo Condomínio ao mesmo tempo.
            throw new ApiBusinessException(HttpStatus.CONFLICT, "CONDOMINIO_LINK_CONCURRENT",
                    "O link deste condomínio acabou de ser gerado. Tente de novo.");
        }
    }

    private String novoCodigoLivre() {
        for (int tentativa = 0; tentativa < 5; tentativa++) {
            String codigo = novoCodigo();
            if (links.findByCodigo(codigo).isEmpty()) return codigo;
        }
        throw new IllegalStateException("Não foi possível gerar um código de entrada único");
    }

    static String novoCodigo() {
        StringBuilder codigo = new StringBuilder(TAMANHO);
        for (int i = 0; i < TAMANHO; i++) codigo.append(ALFABETO.charAt(RANDOM.nextInt(ALFABETO.length())));
        return codigo.toString();
    }

    /** Aceita minúsculas, espaços e hífens de quem digita o código. */
    static String normalizar(String codigo) {
        return codigo == null ? "" : codigo.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private CondominioLinkEntrada linkValido(String codigo) {
        String normalizado = normalizar(codigo);
        if (normalizado.length() != TAMANHO) throw linkInvalido();
        CondominioLinkEntrada link = links.findByCodigo(normalizado).orElseThrow(CondominioLinkEntradaService::linkInvalido);
        Empresa empresa = link.getEmpresa();
        if (!Boolean.TRUE.equals(empresa.getAtivo()) || empresa.getEncerradaEm() != null
                || !Boolean.TRUE.equals(link.getCondominio().getAtivo())) {
            throw linkInvalido();
        }
        return link;
    }

    private static String vinculoAtual(User user, CondominioLinkEntrada link) {
        if (user.getEmpresa() == null && user.getCondominio() == null) return "NENHUM";
        boolean mesmaEmpresa = user.getEmpresa() != null
                && user.getEmpresa().getId().equals(link.getEmpresa().getId());
        if (!mesmaEmpresa) return "OUTRO_CONDOMINIO";
        if (user.getCondominio() == null) return "NENHUM";
        return user.getCondominio().getIdCondominio().equals(link.getCondominio().getIdCondominio())
                ? "ESTE_CONDOMINIO" : "OUTRO_CONDOMINIO";
    }

    private LinkEntradaResponse response(CondominioLinkEntrada link) {
        String url = baseUrl.isEmpty() ? null : baseUrl + "/" + link.getCodigo();
        return new LinkEntradaResponse(link.getCondominio().getIdCondominio(), link.getCondominio().getNome(),
                link.getCodigo(), url, link.getGeradoEm());
    }

    private ConsumeInvitationResponse response(User user) {
        return new ConsumeInvitationResponse("LINKED", tokens.generateToken(user),
                user.getEmpresa().getId(), user.getCondominio().getIdCondominio(),
                user.getCpfVerifiedAt() == null ? "UNVERIFIED" : "VERIFIED", false);
    }

    private Gestao gestao(String condominioId) {
        User gestor = autenticado();
        String empresaId = EmpresaContext.require();
        if (gestor.getEmpresa() == null || !empresaId.equals(gestor.getEmpresa().getId())) {
            throw new ApiBusinessException(HttpStatus.FORBIDDEN, "TENANT_MISMATCH",
                    "Gestor não pertence à empresa autenticada");
        }
        Condominio condominio = condominios.findByIdCondominioAndEmpresaId(condominioId, empresaId)
                .filter(c -> Boolean.TRUE.equals(c.getAtivo()))
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND,
                        "CONDOMINIUM_NOT_FOUND", "Condomínio não encontrado"));
        return new Gestao(gestor, empresaId, condominio);
    }

    private record Gestao(User gestor, String empresaId, Condominio condominio) {}

    private static User autenticado() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
            throw new ApiBusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticação obrigatória");
        }
        return user;
    }

    private static ApiBusinessException linkInvalido() {
        return new ApiBusinessException(HttpStatus.NOT_FOUND, "CONDOMINIO_LINK_INVALID",
                "Link de entrada inválido ou desativado");
    }
}

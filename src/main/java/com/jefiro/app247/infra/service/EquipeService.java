package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.ConviteEquipe;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.UserResponseDTO;
import com.jefiro.app247.domain.model.dto.auth.AuthResponse;
import com.jefiro.app247.domain.model.dto.equipe.AceitarConviteEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.AtualizarMembroEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeEmailRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipePublicoResponse;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeResponse;
import com.jefiro.app247.domain.model.dto.equipe.MembroEquipeResponse;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.exception.InvalidPasswordException;
import com.jefiro.app247.infra.repository.ConviteEquipeRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Equipe da Empresa: convite por link para GERENTE/ADMIN, aceite público e gestão dos membros.
 * <p>
 * Só ADMIN convida, revoga e altera membros; GERENTE apenas lista a equipe. Tudo é limitado à
 * Empresa do JWT ({@link EmpresaContext}). O token do convite sai uma única vez (link/e-mail) e o
 * banco guarda só o SHA-256.
 */
@Service
public class EquipeService {
    static final Set<RoleUser> PAPEIS_EQUIPE = Set.of(RoleUser.ADMIN, RoleUser.GERENTE);
    private static final Logger log = LoggerFactory.getLogger(EquipeService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter EXPIRA_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(TimePolicy.DISPLAY_ZONE);

    @Autowired private ConviteEquipeRepository convites;
    @Autowired private UserRepository users;
    @Autowired private EmpresaRepository empresas;
    @Autowired private CpfService cpfs;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private TokenService tokens;
    @Autowired private AuditLogService auditLog;
    @Autowired private RedisTemplate<String, Object> redisTemplate;

    @Value("${app247.equipe.convite-ttl:PT72H}")
    private Duration conviteTtl;
    @Value("${app247.equipe.convite-url:}")
    private String conviteUrl;

    // ---------------------------------------------------------------- gestor

    @Transactional
    public ConviteEquipeResponse convidar(ConviteEquipeRequest request) {
        User admin = requireAdmin();
        Empresa empresa = empresaDoContexto();
        RoleUser papel = requirePapelEquipe(request.papel());
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        users.findByEmail(email)
                .filter(u -> u.getEmpresa() != null && empresa.getId().equals(u.getEmpresa().getId())
                        && PAPEIS_EQUIPE.contains(u.getRole()))
                .ifPresent(u -> {
                    throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_ALREADY_MEMBER",
                            "Este e-mail já pertence a um membro da equipe");
                });

        // Um convite pendente por e-mail: o novo substitui o anterior (link antigo deixa de valer).
        for (ConviteEquipe anterior : convites.findPendentesPorEmail(empresa.getId(), email, now)) {
            anterior.setRevokedAt(now);
        }

        String token = randomToken();
        ConviteEquipe convite = new ConviteEquipe();
        convite.setEmpresa(empresa);
        convite.setNome(request.nome().trim());
        convite.setEmail(email);
        convite.setPapel(papel);
        convite.setTokenHash(sha256(token));
        convite.setCreatedBy(users.getReferenceById(admin.getIdUser()));
        convite.setExpiresAt(now.plus(conviteTtl));
        convites.save(convite);

        auditLog.record(empresa, "STAFF_INVITED", "ConviteEquipe", convite.getId(), null,
                Map.of("email", email, "papel", papel.name()), Map.of());

        String link = link(token);
        enfileirarEmailAposCommit(new ConviteEquipeEmailRequest(email, convite.getNome(), nomeEmpresa(empresa),
                papel.name(), token, link, EXPIRA_FORMAT.format(convite.getExpiresAt())));
        return ConviteEquipeResponse.from(convite, token, link);
    }

    @Transactional(readOnly = true)
    public List<ConviteEquipeResponse> convitesPendentes() {
        User admin = requireAdmin();
        return convites.findPendentes(admin.getEmpresa().getId(), Instant.now()).stream()
                .map(ConviteEquipeResponse::from)
                .toList();
    }

    @Transactional
    public void revogar(String conviteId) {
        User admin = requireAdmin();
        ConviteEquipe convite = convites.findByIdAndEmpresaId(conviteId, admin.getEmpresa().getId())
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "STAFF_INVITATION_NOT_FOUND",
                        "Convite não encontrado"));
        if (!convite.isPendente(Instant.now())) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_INVITATION_NOT_PENDING",
                    "O convite já foi aceito, revogado ou expirou");
        }
        convite.setRevokedAt(Instant.now());
        auditLog.record(empresaDoContexto(), "STAFF_INVITE_REVOKED", "ConviteEquipe", convite.getId(),
                null, null, Map.of("email", convite.getEmail()));
    }

    @Transactional(readOnly = true)
    public List<MembroEquipeResponse> membros() {
        String empresaId = EmpresaContext.require();
        return users.findAllByEmpresaIdAndRoleInOrderByNome(empresaId, PAPEIS_EQUIPE).stream()
                .map(MembroEquipeResponse::from)
                .toList();
    }

    @Transactional
    public MembroEquipeResponse atualizarMembro(String userId, AtualizarMembroEquipeRequest request) {
        User admin = requireAdmin();
        String empresaId = admin.getEmpresa().getId();
        // Serializa alterações de equipe da mesma Empresa (regra do último ADMIN ativo).
        Empresa empresa = empresas.findByIdForUpdate(empresaId)
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "COMPANY_NOT_FOUND",
                        "Empresa não encontrada"));
        if (admin.getIdUser().equals(userId)) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_SELF_CHANGE",
                    "Você não pode alterar o próprio papel ou desativar a própria conta");
        }
        User membro = users.findByIdUserAndEmpresaId(userId, empresaId)
                .filter(u -> PAPEIS_EQUIPE.contains(u.getRole()))
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "STAFF_MEMBER_NOT_FOUND",
                        "Membro da equipe não encontrado"));

        RoleUser papelAntes = membro.getRole();
        boolean ativoAntes = Boolean.TRUE.equals(membro.getAtivo());
        RoleUser papelDepois = request.papel() == null ? papelAntes : requirePapelEquipe(request.papel());
        boolean ativoDepois = request.ativo() == null ? ativoAntes : request.ativo();
        if (papelAntes == papelDepois && ativoAntes == ativoDepois) return MembroEquipeResponse.from(membro);

        boolean deixaDeSerAdminAtivo = papelAntes == RoleUser.ADMIN && ativoAntes
                && (papelDepois != RoleUser.ADMIN || !ativoDepois);
        if (deixaDeSerAdminAtivo && users.countByEmpresaIdAndRoleAndAtivoTrue(empresaId, RoleUser.ADMIN) <= 1) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "LAST_ADMIN",
                    "A Empresa precisa de pelo menos um administrador ativo");
        }

        membro.setRole(papelDepois);
        membro.setAtivo(ativoDepois);
        membro.setUpdatedAt(Instant.now());
        users.save(membro);
        auditLog.record(empresa, "STAFF_UPDATED", "User", membro.getIdUser(),
                Map.of("papel", papelAntes.name(), "ativo", ativoAntes),
                Map.of("papel", papelDepois.name(), "ativo", ativoDepois), Map.of());
        return MembroEquipeResponse.from(membro);
    }

    // ---------------------------------------------------------------- público (aceite)

    @Transactional(readOnly = true)
    public ConviteEquipePublicoResponse consultar(String token) {
        ConviteEquipe convite = convites.findByTokenHash(sha256(token))
                .filter(c -> utilizavel(c, Instant.now()))
                .orElseThrow(EquipeService::conviteInvalido);
        return new ConviteEquipePublicoResponse(nomeEmpresa(convite.getEmpresa()), convite.getNome(),
                mascararEmail(convite.getEmail()), convite.getPapel(), convite.getExpiresAt());
    }

    /**
     * CPF sem conta → cria a conta com o e-mail do convite. CPF com conta → exige a senha atual
     * (o link não pode servir para tomar uma conta alheia) e só aceita conta sem Empresa ou cliente
     * da própria Empresa. A senha é conferida antes de qualquer outra regra, para o aceite não
     * revelar o estado de contas de terceiros.
     */
    @Transactional
    public AuthResponse aceitar(AceitarConviteEquipeRequest request) {
        Instant now = Instant.now();
        ConviteEquipe convite = convites.findByTokenHashForUpdate(sha256(request.token()))
                .filter(c -> utilizavel(c, now))
                .orElseThrow(EquipeService::conviteInvalido);
        Empresa empresa = convite.getEmpresa();
        String cpf = cpfs.requireValid(request.cpf());

        User existente = users.getByCpf(cpf).flatMap(u -> users.findByIdForUpdate(u.getIdUser())).orElse(null);
        User membro;
        boolean contaExistente = existente != null;
        if (existente == null) {
            if (users.existsByEmailIgnoreCase(convite.getEmail())) {
                throw new ApiBusinessException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED",
                        "Já existe uma conta com o e-mail do convite. Entre com o CPF dessa conta.");
            }
            membro = users.save(User.builder()
                    .empresa(empresa)
                    .nome(convite.getNome())
                    .sobrenome(blankToNull(request.sobrenome()))
                    .email(convite.getEmail())
                    .senha(passwordEncoder.encode(request.senha()))
                    .cpf(cpf)
                    .role(convite.getPapel())
                    .ativo(true)
                    // Quem abriu o link recebeu o e-mail do convite.
                    .emailVerificado(true)
                    .build());
        } else {
            if (!passwordEncoder.matches(request.senha(), existente.getSenha())) {
                throw new InvalidPasswordException("CPF ou senha inválidos");
            }
            validarContaExistente(existente, empresa);
            existente.setEmpresa(empresa);
            existente.setRole(convite.getPapel());
            existente.setUpdatedAt(now);
            membro = users.save(existente);
        }

        membro.setUltimoLogin(now); // o aceite já abre a sessão
        convite.setAcceptedBy(membro);
        convite.setAcceptedAt(now);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("userId", membro.getIdUser());
        metadata.put("papel", convite.getPapel().name());
        metadata.put("contaExistente", contaExistente);
        auditLog.record(empresa, "STAFF_INVITE_ACCEPTED", "ConviteEquipe", convite.getId(), null, null, metadata);
        return new AuthResponse(tokens.generateToken(membro), new UserResponseDTO(membro));
    }

    // ---------------------------------------------------------------- regras

    /** O principal vem do filtro, fora de sessão: a Empresa dele é um proxy lazy. */
    private Empresa empresaDoContexto() {
        return empresas.findById(EmpresaContext.require())
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "COMPANY_NOT_FOUND",
                        "Empresa não encontrada"));
    }

    private static void validarContaExistente(User conta, Empresa empresa) {
        if (!Boolean.TRUE.equals(conta.getAtivo())) {
            throw new ApiBusinessException(HttpStatus.FORBIDDEN, "USER_DISABLED", "Usuário desativado");
        }
        if (conta.getRole() == RoleUser.PLATAFORMA) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_ACCOUNT_NOT_ELIGIBLE",
                    "Esta conta não pode entrar em uma equipe");
        }
        if (conta.getEmpresa() == null) return;
        if (!empresa.getId().equals(conta.getEmpresa().getId())) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_ACCOUNT_OTHER_COMPANY",
                    "Esta conta já pertence a outra empresa");
        }
        if (PAPEIS_EQUIPE.contains(conta.getRole())) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "STAFF_ALREADY_MEMBER",
                    "Esta conta já faz parte da equipe");
        }
    }

    private static boolean utilizavel(ConviteEquipe convite, Instant now) {
        Empresa empresa = convite.getEmpresa();
        return convite.isPendente(now) && Boolean.TRUE.equals(empresa.getAtivo()) && empresa.getEncerradaEm() == null;
    }

    private static RoleUser requirePapelEquipe(RoleUser papel) {
        if (papel == null || !PAPEIS_EQUIPE.contains(papel)) {
            throw new ApiBusinessException(HttpStatus.BAD_REQUEST, "STAFF_ROLE_INVALID",
                    "Papel deve ser GERENTE ou ADMIN");
        }
        return papel;
    }

    private static User requireAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof User user)) {
            throw new ApiBusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticação obrigatória");
        }
        String empresaId = EmpresaContext.require();
        if (user.getRole() != RoleUser.ADMIN || user.getEmpresa() == null
                || !empresaId.equals(user.getEmpresa().getId())) {
            throw new ApiBusinessException(HttpStatus.FORBIDDEN, "STAFF_MANAGEMENT_FORBIDDEN",
                    "Somente um administrador da Empresa pode gerenciar a equipe");
        }
        return user;
    }

    private void enfileirarEmailAposCommit(ConviteEquipeEmailRequest email) {
        Runnable push = () -> {
            try {
                redisTemplate.opsForList().leftPush(ConviteEquipeEmailService.QUEUE, email);
            } catch (RuntimeException e) {
                // O convite já existe; o ADMIN ainda tem o link na resposta para repassar.
                log.error("[EMAIL] operation=ENQUEUE_STAFF_INVITATION status=FAILED", e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    push.run();
                }
            });
        } else {
            push.run();
        }
    }

    private String link(String token) {
        if (conviteUrl == null || conviteUrl.isBlank()) return null;
        return conviteUrl + (conviteUrl.contains("?") ? "&" : "?") + "token=" + token;
    }

    private static String nomeEmpresa(Empresa empresa) {
        String exibicao = empresa.getNomeExibicao();
        return exibicao != null && !exibicao.isBlank() ? exibicao : empresa.getNomeFantasia();
    }

    static String mascararEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return "***" + email.substring(Math.max(at, 0));
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiBusinessException conviteInvalido() {
        return new ApiBusinessException(HttpStatus.NOT_FOUND, "STAFF_INVITATION_INVALID",
                "Convite inválido ou expirado");
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        if (value == null || value.isBlank()) throw conviteInvalido();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }
}

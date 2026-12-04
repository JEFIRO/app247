package com.jefiro.app247.infra.service.plataforma;

import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaEmpresaDetalheResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaStatusRequest;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaTerminalResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaUsuarioResponse;
import com.jefiro.app247.domain.model.terminal.Terminal;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.TerminalRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.AuditLogService;
import com.jefiro.app247.infra.service.TelemetryThresholds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/**
 * Ações do dono da plataforma: suspender/reativar Empresa, Usuário e Terminal.
 * <p>
 * Todas são reversíveis: mexem só no flag {@code ativo}, que já é conferido a cada requisição
 * ({@code SecurityFilter} para usuários/Empresa, {@code TerminalRequestAuthorizationService} para
 * Terminais). O encerramento definitivo de Empresa continua exclusivo do ADMIN dela.
 * Cada mudança fica no AuditLog do tenant afetado, com actor_type PLATFORM e o motivo.
 */
@Service
public class PlataformaAcaoService {
    public static final String ACTOR_TYPE = "PLATFORM";
    private static final Logger log = LoggerFactory.getLogger(PlataformaAcaoService.class);

    @Autowired private EmpresaRepository empresaRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private TerminalRepository terminalRepository;
    @Autowired private AuditLogService auditLogService;
    @Autowired private PlataformaConsultaService consultaService;
    @Autowired private TelemetryThresholds thresholds;

    @Transactional
    public PlataformaEmpresaDetalheResponse alterarStatusEmpresa(String empresaId, PlataformaStatusRequest request) {
        Empresa empresa = empresaRepository.findByIdForUpdate(empresaId)
                .orElseThrow(PlataformaConsultaService::empresaNaoEncontrada);
        boolean ativo = request.ativo();
        if (ativo && empresa.isDefinitivamenteEncerrada()) {
            throw new ApiBusinessException(HttpStatus.CONFLICT, "COMPANY_CLOSED",
                    "Empresa encerrada definitivamente não pode ser reativada");
        }
        if (Boolean.valueOf(ativo).equals(empresa.getAtivo())) return consultaService.empresa(empresaId);

        empresa.setAtivo(ativo);
        empresaRepository.save(empresa);
        auditLogService.record(empresa, ativo ? "PLATFORM_COMPANY_REACTIVATED" : "PLATFORM_COMPANY_SUSPENDED",
                "Empresa", empresa.getId(), Map.of("ativo", !ativo), Map.of("ativo", ativo),
                Map.of("motivo", request.motivo().trim()));
        return consultaService.empresa(empresaId);
    }

    @Transactional
    public PlataformaUsuarioResponse alterarStatusUsuario(String userId, PlataformaStatusRequest request) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "Usuário não encontrado"));
        if (user.getRole() == RoleUser.PLATAFORMA) {
            throw new ApiBusinessException(HttpStatus.FORBIDDEN, "PLATFORM_USER_PROTECTED",
                    "Contas da plataforma não podem ser alteradas por este painel");
        }
        boolean ativo = request.ativo();
        if (Boolean.valueOf(ativo).equals(user.getAtivo())) return PlataformaUsuarioResponse.from(user);

        user.setAtivo(ativo);
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);
        String action = ativo ? "PLATFORM_USER_REACTIVATED" : "PLATFORM_USER_SUSPENDED";
        if (user.getEmpresa() != null) {
            auditLogService.record(user.getEmpresa(), action, "User", user.getIdUser(),
                    Map.of("ativo", !ativo), Map.of("ativo", ativo), Map.of("motivo", request.motivo().trim()));
        } else {
            // audit_log exige empresa_id; cliente global do App Cliente fica registrado no log da aplicação.
            log.warn("platform_action action={} entityType=User entityId={} platformUserId={} motivo=\"{}\"",
                    action, user.getIdUser(), atorId(), request.motivo().trim());
        }
        return PlataformaUsuarioResponse.from(user);
    }

    @Transactional
    public PlataformaTerminalResponse alterarStatusTerminal(String terminalId, PlataformaStatusRequest request) {
        Terminal terminal = terminalRepository.findByIdForCredentialUpdate(terminalId)
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "TERMINAL_NOT_FOUND",
                        "Terminal não encontrado"));
        boolean ativo = request.ativo();
        if (!Boolean.valueOf(ativo).equals(terminal.getAtivo())) {
            terminal.setAtivo(ativo);
            terminal.setUpdate_at(Instant.now());
            terminalRepository.save(terminal);
            auditLogService.record(terminal.getCondominio().getEmpresa(),
                    ativo ? "PLATFORM_TERMINAL_REACTIVATED" : "PLATFORM_TERMINAL_SUSPENDED",
                    "Terminal", terminal.getIdTerminal(), Map.of("ativo", !ativo), Map.of("ativo", ativo),
                    Map.of("motivo", request.motivo().trim()));
        }
        return PlataformaTerminalResponse.from(terminal, Instant.now().minusSeconds(thresholds.getOfflineSeconds()));
    }

    private static String atorId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof User user ? user.getIdUser() : null;
    }
}

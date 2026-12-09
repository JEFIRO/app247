package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.terminal.Terminal;
import com.jefiro.app247.infra.dto.onboarding.CadastroCompletoRequest;
import com.jefiro.app247.infra.dto.onboarding.OnboardingResponse;
import com.jefiro.app247.infra.repository.TerminalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnboardingService {
    private final EmpresaService empresaService;
    private final UserService userService;
    private final CondominioService condominioService;
    private final TerminalService terminalService;
    private final TerminalRepository terminalRepository;

    public OnboardingService(EmpresaService empresaService, UserService userService,
                             CondominioService condominioService, TerminalService terminalService,
                             TerminalRepository terminalRepository) {
        this.empresaService = empresaService;
        this.userService = userService;
        this.condominioService = condominioService;
        this.terminalService = terminalService;
        this.terminalRepository = terminalRepository;
    }

    @Transactional
    public OnboardingResponse executar(CadastroCompletoRequest request) {
        Empresa empresa = empresaService.newEmpresa(new Empresa(request.empresa()));
        User gestor = userService.cadastrarGestor(request.gestor(), empresa);

        if (request.condominio() == null) {
            // Só gestor e Empresa: Condomínio e Terminal vêm depois, pelo painel.
            return new OnboardingResponse(gestor.getIdUser(), empresa.getId(), null, null);
        }

        Condominio condominio = condominioService.salvarNovo(request.condominio(), empresa);
        gestor.setCondominio(condominio);

        String terminalId = null;
        if (request.terminal() != null) {
            Terminal terminal = terminalService.construir(request.terminal(), condominio);
            terminalId = terminalRepository.save(terminal).getIdTerminal();
        }

        return new OnboardingResponse(gestor.getIdUser(), empresa.getId(),
                condominio.getIdCondominio(), terminalId);
    }
}

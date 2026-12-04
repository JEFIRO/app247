package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.appclient.CondominioLinkContracts.EntrarCondominioRequest;
import com.jefiro.app247.domain.model.dto.appclient.CondominioLinkContracts.LinkEntradaPreviewResponse;
import com.jefiro.app247.domain.model.dto.appclient.CondominioLinkContracts.LinkEntradaResponse;
import com.jefiro.app247.domain.model.dto.appclient.TenantLinkContracts.ConsumeInvitationResponse;
import com.jefiro.app247.infra.service.CondominioLinkEntradaService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/** QR fixo e link de grupo para o cliente entrar no Condomínio pelo App Cliente. */
@RestController
public class CondominioLinkEntradaController {
    private final CondominioLinkEntradaService service;

    public CondominioLinkEntradaController(CondominioLinkEntradaService service) {
        this.service = service;
    }

    @GetMapping("/admin/app-cliente/condominios/{condominioId}/link-entrada")
    public LinkEntradaResponse obter(@PathVariable String condominioId) {
        return service.obter(condominioId);
    }

    @PostMapping("/admin/app-cliente/condominios/{condominioId}/link-entrada/regenerar")
    public LinkEntradaResponse regenerar(@PathVariable String condominioId) {
        return service.regenerar(condominioId);
    }

    @GetMapping("/app-cliente/link-entrada/{codigo}")
    public LinkEntradaPreviewResponse preview(@PathVariable String codigo) {
        return service.preview(codigo);
    }

    @PostMapping("/app-cliente/link-entrada")
    public ConsumeInvitationResponse entrar(@Valid @RequestBody EntrarCondominioRequest request) {
        return service.entrar(request.codigo());
    }
}

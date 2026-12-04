package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.plataforma.PlataformaAtividadeResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaEmpresaDetalheResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaEmpresaResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaResumoResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaStatusRequest;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaTerminalResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaUsuarioResponse;
import com.jefiro.app247.infra.service.plataforma.PlataformaAcaoService;
import com.jefiro.app247.infra.service.plataforma.PlataformaConsultaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Painel do dono da plataforma (ROLE_PLATAFORMA): visão de todos os tenants e suspensão reversível. */
@RestController
@RequestMapping("/plataforma")
@Tag(name = "Plataforma", description = "Painel do dono da plataforma (todas as Empresas)")
public class PlataformaController {
    @Autowired private PlataformaConsultaService consulta;
    @Autowired private PlataformaAcaoService acoes;

    @GetMapping("/resumo")
    @Operation(summary = "Indicadores consolidados de todas as Empresas")
    public ResponseEntity<PlataformaResumoResponse> resumo() {
        return ResponseEntity.ok(consulta.resumo());
    }

    @GetMapping("/empresas")
    @Operation(summary = "Empresas com contagens e vendas dos últimos 30 dias")
    public ResponseEntity<Page<PlataformaEmpresaResponse>> empresas(
            @RequestParam(required = false) String busca,
            @RequestParam(required = false) Boolean ativo,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(consulta.empresas(busca, ativo, pageable));
    }

    @GetMapping("/empresas/{empresaId}")
    public ResponseEntity<PlataformaEmpresaDetalheResponse> empresa(@PathVariable String empresaId) {
        return ResponseEntity.ok(consulta.empresa(empresaId));
    }

    @PatchMapping("/empresas/{empresaId}/status")
    @Operation(summary = "Suspende ou reativa uma Empresa (não encerra definitivamente)")
    public ResponseEntity<PlataformaEmpresaDetalheResponse> statusEmpresa(
            @PathVariable String empresaId, @RequestBody @Valid PlataformaStatusRequest request) {
        return ResponseEntity.ok(acoes.alterarStatusEmpresa(empresaId, request));
    }

    @GetMapping("/terminais")
    public ResponseEntity<Page<PlataformaTerminalResponse>> terminais(
            @RequestParam(required = false) String empresaId,
            @RequestParam(required = false) Boolean ativo,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(consulta.terminais(empresaId, ativo, pageable));
    }

    @PatchMapping("/terminais/{terminalId}/status")
    public ResponseEntity<PlataformaTerminalResponse> statusTerminal(
            @PathVariable String terminalId, @RequestBody @Valid PlataformaStatusRequest request) {
        return ResponseEntity.ok(acoes.alterarStatusTerminal(terminalId, request));
    }

    @GetMapping("/usuarios")
    public ResponseEntity<Page<PlataformaUsuarioResponse>> usuarios(
            @RequestParam(required = false) String empresaId,
            @RequestParam(required = false) String busca,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(consulta.usuarios(empresaId, busca, pageable));
    }

    @PatchMapping("/usuarios/{userId}/status")
    public ResponseEntity<PlataformaUsuarioResponse> statusUsuario(
            @PathVariable String userId, @RequestBody @Valid PlataformaStatusRequest request) {
        return ResponseEntity.ok(acoes.alterarStatusUsuario(userId, request));
    }

    @GetMapping("/atividade")
    @Operation(summary = "Ações feitas pelo painel da plataforma, mais recentes primeiro")
    public ResponseEntity<Page<PlataformaAtividadeResponse>> atividade(@PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(consulta.atividade(pageable));
    }
}

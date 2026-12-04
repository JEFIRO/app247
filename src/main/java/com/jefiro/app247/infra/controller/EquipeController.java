package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.equipe.AtualizarMembroEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeResponse;
import com.jefiro.app247.domain.model.dto.equipe.MembroEquipeResponse;
import com.jefiro.app247.infra.service.EquipeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Equipe da Empresa do JWT. Leitura: ADMIN/GERENTE. Convites e alterações: só ADMIN. */
@RestController
@RequestMapping("/admin/equipe")
@Tag(name = "Equipe", description = "Funcionários (GERENTE/ADMIN) da Empresa e convites por link")
public class EquipeController {
    @Autowired private EquipeService equipe;

    @GetMapping
    @Operation(summary = "Lista os membros (ADMIN e GERENTE) da Empresa")
    public ResponseEntity<List<MembroEquipeResponse>> membros() {
        return ResponseEntity.ok(equipe.membros());
    }

    @PatchMapping("/{userId}")
    @Operation(summary = "Troca o papel ou ativa/desativa um membro (somente ADMIN)")
    public ResponseEntity<MembroEquipeResponse> atualizar(@PathVariable String userId,
                                                          @RequestBody @Valid AtualizarMembroEquipeRequest request) {
        return ResponseEntity.ok(equipe.atualizarMembro(userId, request));
    }

    @PostMapping("/convites")
    @Operation(summary = "Convida um funcionário por e-mail (somente ADMIN); token e link vêm só nesta resposta")
    public ResponseEntity<ConviteEquipeResponse> convidar(@RequestBody @Valid ConviteEquipeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(equipe.convidar(request));
    }

    @GetMapping("/convites")
    @Operation(summary = "Convites pendentes (somente ADMIN)")
    public ResponseEntity<List<ConviteEquipeResponse>> convites() {
        return ResponseEntity.ok(equipe.convitesPendentes());
    }

    @DeleteMapping("/convites/{conviteId}")
    @Operation(summary = "Revoga um convite pendente (somente ADMIN)")
    public ResponseEntity<Void> revogar(@PathVariable String conviteId) {
        equipe.revogar(conviteId);
        return ResponseEntity.noContent().build();
    }
}

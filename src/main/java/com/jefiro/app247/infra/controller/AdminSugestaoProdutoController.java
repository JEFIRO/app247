package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.sugestao.SugestaoProdutoContracts.*;
import com.jefiro.app247.domain.model.enum_type.StatusSugestaoProduto;
import com.jefiro.app247.infra.service.SugestaoProdutoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/sugestoes-produto")
@Tag(name = "Sugestões de produto", description = "Sugestões dos moradores agrupadas por condomínio (ADMIN e GERENTE)")
@SecurityRequirement(name = "bearerAuth")
public class AdminSugestaoProdutoController {
    @Autowired private SugestaoProdutoService service;

    @GetMapping
    @Operation(summary = "Lista as sugestões agrupadas por condomínio e nome, ordenadas pelo número de moradores")
    public List<SugestaoGrupoResponse> listar(@RequestParam(required = false) String condominioId,
                                              @RequestParam(required = false) StatusSugestaoProduto status) {
        return service.listar(condominioId, status);
    }

    @PutMapping("/status")
    @Operation(summary = "Marca um grupo de sugestões (uso interno; o morador não é notificado)")
    public SugestaoStatusResponse alterarStatus(@Valid @RequestBody SugestaoStatusRequest request) {
        return service.alterarStatus(request);
    }
}

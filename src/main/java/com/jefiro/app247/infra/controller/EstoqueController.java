package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.ProdutoDisponibilidadeRequest;
import com.jefiro.app247.domain.model.dto.ProdutoResponse;
import com.jefiro.app247.domain.model.dto.estoque.*;
import com.jefiro.app247.domain.model.enum_type.TipoMovimentacaoEstoque;
import com.jefiro.app247.infra.service.EstoqueService;
import com.jefiro.app247.infra.service.TerminalRequestAuthorizationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class EstoqueController {
    @Autowired private EstoqueService service;
    @Autowired private TerminalRequestAuthorizationService terminalAuthorization;

    /** Sem {@code page} devolve o mercado inteiro (clientes antigos); com {@code page}, uma página. */
    @GetMapping("/condominios/{condominioId}/estoque")
    public ResponseEntity<?> listar(@PathVariable String condominioId,
                                    @RequestParam(required = false) Integer page,
                                    @RequestParam(required = false) String busca,
                                    Pageable pageable) {
        if (page == null) return ResponseEntity.ok(service.listarCondominio(condominioId));
        return ResponseEntity.ok(service.listarCondominio(condominioId, busca, pageable));
    }
    @PostMapping("/condominios/{condominioId}/estoque")
    public ResponseEntity<?> disponibilizar(@PathVariable String condominioId, @RequestBody @Valid EstoqueRequest request) {
        return ResponseEntity.ok(service.disponibilizar(
                condominioId, request.produtoId(), request.quantidade(), request.ativo()));
    }
    @PostMapping("/condominios/{condominioId}/estoque/{produtoId}/entrada")
    public ResponseEntity<?> entrada(@PathVariable String condominioId, @PathVariable String produtoId,
                                     @RequestBody @Valid QuantidadeEstoqueRequest request) {
        return ResponseEntity.ok(service.entrada(condominioId, produtoId, request.quantidade(), request.motivo()));
    }
    @PutMapping("/condominios/{condominioId}/estoque/{produtoId}")
    public ResponseEntity<?> ajustar(@PathVariable String condominioId, @PathVariable String produtoId,
                                     @RequestBody @Valid QuantidadeEstoqueRequest request) {
        return ResponseEntity.ok(service.ajustar(condominioId, produtoId, request.quantidade(), request.motivo()));
    }
    @DeleteMapping("/condominios/{condominioId}/estoque/{produtoId}")
    public ResponseEntity<?> remover(@PathVariable String condominioId, @PathVariable String produtoId) {
        return ResponseEntity.ok(service.remover(condominioId, produtoId));
    }
    @PutMapping("/produtos/{produtoId}/disponibilidade-todos-condominios")
    public ResponseEntity<?> disponivelEmTodos(@PathVariable String produtoId,
                                               @RequestBody @Valid ProdutoDisponibilidadeRequest request) {
        return ResponseEntity.ok(new ProdutoResponse(
                service.definirDisponivelEmTodos(produtoId, request.ativo())));
    }

    @GetMapping("/estoque/geral")
    public ResponseEntity<?> geral() { return ResponseEntity.ok(service.listarGeral()); }

    @GetMapping("/terminais/{terminalId}/produtos-disponiveis")
    public ResponseEntity<?> produtosDoTerminal(
            @PathVariable String terminalId,
            @RequestHeader(value = "X-Terminal-Token", required = false) String credential) {
        terminalAuthorization.authorize(credential, terminalId);
        return ResponseEntity.ok(service.listarProdutosDoTerminal(terminalId));
    }

    @GetMapping("/condominios/{condominioId}/estoque/movimentacoes")
    public ResponseEntity<?> movimentacoes(@PathVariable String condominioId,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) String produtoId,
                                           @RequestParam(required = false) List<TipoMovimentacaoEstoque> tipo,
                                           Pageable pageable) {
        if (page == null) return ResponseEntity.ok(service.listarMovimentacoes(condominioId));
        return ResponseEntity.ok(service.listarMovimentacoes(condominioId, produtoId, tipo, pageable));
    }
}

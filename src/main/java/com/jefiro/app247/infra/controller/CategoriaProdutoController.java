package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.categoria.CategoriaProdutoRequest;
import com.jefiro.app247.domain.model.dto.categoria.CategoriaProdutoResponse;
import com.jefiro.app247.domain.model.dto.categoria.CategoriasProdutoResponse;
import com.jefiro.app247.infra.service.CategoriaProdutoService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Categorias de produto da Empresa, com a margem de cada uma e a regra "não baixar o preço". */
@RestController
@RequestMapping("/categorias-produto")
public class CategoriaProdutoController {
    private final CategoriaProdutoService service;

    public CategoriaProdutoController(CategoriaProdutoService service) {
        this.service = service;
    }

    @GetMapping
    public CategoriasProdutoResponse listar() { return service.listar(); }

    @PostMapping
    public CategoriaProdutoResponse criar(@RequestBody CategoriaProdutoRequest request) { return service.criar(request); }

    @PutMapping("/{id}")
    public CategoriaProdutoResponse atualizar(@PathVariable String id, @RequestBody CategoriaProdutoRequest request) {
        return service.atualizar(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remover(@PathVariable String id) {
        service.remover(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/regras")
    public CategoriasProdutoResponse regras(@RequestBody Map<String, Boolean> body) {
        Boolean naoReduzir = body.get("naoReduzirPreco");
        if (naoReduzir == null) throw new IllegalArgumentException("Informe naoReduzirPreco");
        return service.definirNaoReduzirPreco(naoReduzir);
    }
}

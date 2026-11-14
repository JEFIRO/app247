package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.notafiscal.CertificadoDigitalResponse;
import com.jefiro.app247.infra.service.CertificadoDigitalService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/empresas/me/certificado-digital")
public class CertificadoDigitalController {
    private final CertificadoDigitalService service;

    public CertificadoDigitalController(CertificadoDigitalService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<CertificadoDigitalResponse> situacao() {
        return ResponseEntity.ok(service.situacao());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CertificadoDigitalResponse> salvar(@RequestPart("file") MultipartFile file,
                                                             @RequestParam("senha") String senha) throws IOException {
        return ResponseEntity.ok(service.salvar(file, senha));
    }

    @DeleteMapping
    public ResponseEntity<CertificadoDigitalResponse> remover() {
        return ResponseEntity.ok(service.remover());
    }
}

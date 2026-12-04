package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.infra.dto.mercadopago.MercadoPagoTerminalResponse;
import com.jefiro.app247.infra.dto.mercadopago.MercadoPagoSetupStatusResponse;
import com.jefiro.app247.infra.dto.mercadopago.MercadoPagoOauthResultResponse;
import com.jefiro.app247.infra.service.MercadoPagoTerminalService;
import com.jefiro.app247.infra.service.MercadoPagoSetupStatusService;
import com.jefiro.app247.infra.service.OauthMercadoPagoService;
import jakarta.servlet.http.HttpServletResponse;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.web.PaginaPublica;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

@RestController
public class OauthMercadoPagoController {
    private static final Logger log = LoggerFactory.getLogger(OauthMercadoPagoController.class);
    private final OauthMercadoPagoService oauthService;
    private final MercadoPagoTerminalService terminalService;
    private final MercadoPagoSetupStatusService setupStatusService;

    public OauthMercadoPagoController(OauthMercadoPagoService oauthService,
                                      MercadoPagoTerminalService terminalService,
                                      MercadoPagoSetupStatusService setupStatusService) {
        this.oauthService = oauthService;
        this.terminalService = terminalService;
        this.setupStatusService = setupStatusService;
    }

    @GetMapping("/mercado-pago/oauth")
    public void conectar(HttpServletResponse response, @AuthenticationPrincipal User gestor,
                         @RequestParam(defaultValue = "false") boolean replace) throws IOException {
        response.sendRedirect(oauthService.url(gestor, replace));
    }

    @Deprecated
    @GetMapping("/mp/oauth/mercadopago/{idUser}")
    public void conectarLegado(HttpServletResponse response, @PathVariable String idUser,
                               @AuthenticationPrincipal User gestor) throws IOException {
        response.sendRedirect(oauthService.url(gestor));
    }

    @GetMapping({"/mercado-pago/oauth/callback", "/mp/oauth/callback"})
    public ResponseEntity<String> callback(@RequestParam(required = false) String code,
                                           @RequestParam(required = false) String state,
                                           @RequestParam(required = false) String error) {
        String voltar = "Volte ao App 24/7. A tela Mercado Pago se atualiza sozinha.";
        if (error != null || code == null || state == null) {
            // Ex.: a pessoa tocou em "Cancelar" na tela de autorização do Mercado Pago.
            return PaginaPublica.render(HttpStatus.OK, PaginaPublica.Tom.INFO,
                    "Autorização cancelada",
                    "A conta Mercado Pago não foi vinculada. Para tentar de novo, toque em Vincular conta no App 24/7.",
                    voltar);
        }
        try {
            oauthService.gerarToken(code, state);
            return PaginaPublica.render(HttpStatus.OK, PaginaPublica.Tom.SUCESSO,
                    "Conta Mercado Pago vinculada",
                    "Pronto. Agora vincule cada maquininha Point a um Terminal para receber os pagamentos.",
                    voltar);
        } catch (ApiBusinessException business) {
            return PaginaPublica.render(HttpStatus.CONFLICT, PaginaPublica.Tom.ERRO,
                    "Não deu para vincular",
                    oauthService.mensagemSegura(business.getCode()), voltar);
        } catch (IllegalStateException expirado) {
            return PaginaPublica.render(HttpStatus.BAD_REQUEST, PaginaPublica.Tom.ERRO,
                    "Este link de autorização expirou",
                    "Ele vale por pouco tempo e só pode ser usado uma vez. No App 24/7, toque em Vincular conta de novo.",
                    voltar);
        } catch (RuntimeException failure) {
            log.warn("Falha no callback OAuth do Mercado Pago", failure);
            return PaginaPublica.render(HttpStatus.BAD_GATEWAY, PaginaPublica.Tom.ERRO,
                    "Não deu para vincular",
                    "O Mercado Pago não respondeu como esperado. Tente de novo em alguns minutos.",
                    voltar);
        }
    }

    @DeleteMapping("/mercado-pago/conta")
    public ResponseEntity<Void> desvincularConta() {
        oauthService.desvincularContaAtual();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/mercado-pago/oauth/result")
    public ResponseEntity<MercadoPagoOauthResultResponse> consultarResultadoOauth() {
        MercadoPagoOauthResultResponse result = oauthService.consultarResultado();
        return result == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(result);
    }

    @GetMapping("/mercado-pago/terminais")
    public ResponseEntity<List<MercadoPagoTerminalResponse>> listarTerminais() {
        return ResponseEntity.ok(terminalService.listar());
    }

    @GetMapping("/mercado-pago/status")
    public ResponseEntity<MercadoPagoSetupStatusResponse> consultarStatus() {
        return ResponseEntity.ok(setupStatusService.consultar());
    }

    @Deprecated
    @GetMapping("/mp/oauth/terminal/{idUser}")
    public ResponseEntity<List<MercadoPagoTerminalResponse>> listarTerminaisLegado(@PathVariable String idUser) {
        return ResponseEntity.ok(terminalService.listar());
    }
}

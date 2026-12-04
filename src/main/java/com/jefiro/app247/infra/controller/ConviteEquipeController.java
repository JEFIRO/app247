package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.dto.auth.AuthResponse;
import com.jefiro.app247.domain.model.dto.equipe.AceitarConviteEquipeRequest;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipePublicoResponse;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeTokenRequest;
import com.jefiro.app247.infra.exception.InvalidPasswordException;
import com.jefiro.app247.infra.service.EquipeService;
import com.jefiro.app247.infra.service.PublicAuthRateLimits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rotas públicas do convite de funcionário. Token vai no body (POST), nunca na URL da API,
 * para não ficar em log de proxy.
 */
@RestController
@RequestMapping("/auth/convite-equipe")
@Tag(name = "Equipe", description = "Aceite do convite de funcionário")
public class ConviteEquipeController {
    @Autowired private EquipeService equipe;
    @Autowired private PublicAuthRateLimits authLimits;

    @PostMapping("/consultar")
    @Operation(summary = "Dados do convite para a tela de aceite")
    @ApiResponse(responseCode = "404", description = "STAFF_INVITATION_INVALID")
    public ResponseEntity<ConviteEquipePublicoResponse> consultar(@RequestBody @Valid ConviteEquipeTokenRequest request) {
        return ResponseEntity.ok(equipe.consultar(request.token()));
    }

    @PostMapping("/aceitar")
    @Operation(summary = "Aceita o convite: cria a conta ou vincula a conta existente (senha atual) e devolve o JWT")
    @ApiResponse(responseCode = "429", description = "LOGIN_RATE_LIMITED")
    public ResponseEntity<AuthResponse> aceitar(@RequestBody @Valid AceitarConviteEquipeRequest request,
                                                HttpServletRequest http) {
        // Conta existente é autenticada pela senha: mesmo limite de tentativas do login.
        authLimits.beforeLogin(http.getRemoteAddr(), request.cpf());
        try {
            AuthResponse response = equipe.aceitar(request);
            authLimits.loginSucceeded(request.cpf());
            return ResponseEntity.ok(response);
        } catch (InvalidPasswordException failure) {
            authLimits.loginFailed(request.cpf());
            throw failure;
        }
    }
}

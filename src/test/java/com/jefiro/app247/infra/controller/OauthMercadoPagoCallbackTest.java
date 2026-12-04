package com.jefiro.app247.infra.controller;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.service.MercadoPagoSetupStatusService;
import com.jefiro.app247.infra.service.MercadoPagoTerminalService;
import com.jefiro.app247.infra.service.OauthMercadoPagoService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OauthMercadoPagoCallbackTest {
    private final OauthMercadoPagoService oauth = mock(OauthMercadoPagoService.class);
    private final OauthMercadoPagoController controller = new OauthMercadoPagoController(
            oauth, mock(MercadoPagoTerminalService.class), mock(MercadoPagoSetupStatusService.class));

    @Test
    void sucessoMostraPaginaDeContaVinculada() {
        ResponseEntity<String> page = controller.callback("code", "state", null);
        verify(oauth).gerarToken("code", "state");
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getHeaders().getContentType().isCompatibleWith(MediaType.TEXT_HTML)).isTrue();
        assertThat(page.getBody()).contains("Conta Mercado Pago vinculada");
    }

    @Test
    void cancelamentoNaoTrocaCodigo() {
        ResponseEntity<String> page = controller.callback(null, "state", "access_denied");
        verifyNoInteractions(oauth);
        assertThat(page.getBody()).contains("Autorização cancelada");
    }

    @Test
    void stateExpiradoPedeNovaTentativa() {
        doThrow(new IllegalStateException("State inválido ou expirado")).when(oauth).gerarToken(anyString(), anyString());
        ResponseEntity<String> page = controller.callback("code", "velho", null);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(page.getBody()).contains("expirou").doesNotContain("State inválido");
    }

    @Test
    void contaDeOutraEmpresaMostraMensagemSegura() {
        doThrow(new ApiBusinessException(HttpStatus.CONFLICT, "MERCADO_PAGO_ACCOUNT_ALREADY_LINKED", "x"))
                .when(oauth).gerarToken(anyString(), anyString());
        when(oauth.mensagemSegura("MERCADO_PAGO_ACCOUNT_ALREADY_LINKED")).thenReturn("Já vinculada a outra empresa.");
        ResponseEntity<String> page = controller.callback("code", "state", null);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(page.getBody()).contains("Já vinculada a outra empresa.");
    }
}

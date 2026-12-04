package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipePublicoResponse;
import com.jefiro.app247.infra.service.EquipeService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ConviteEquipePaginaControllerTest {
    private final EquipeService equipe = mock(EquipeService.class);
    private final ConviteEquipePaginaController controller = new ConviteEquipePaginaController(equipe);

    @Test
    void conviteValidoMostraDadosECodigoEscapado() {
        when(equipe.consultar("tok<en")).thenReturn(new ConviteEquipePublicoResponse(
                "Senai", "Ana <b>", "a***@x.com", RoleUser.GERENTE, Instant.parse("2026-12-07T06:55:00Z")));
        ResponseEntity<String> page = controller.pagina("tok<en");
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody())
                .contains("Senai convidou Ana &lt;b&gt; para acessar o painel como Gerente.")
                .contains("tok&lt;en")
                .contains("07/12/2026 às 03:55")
                .doesNotContain("<b>");
    }

    @Test
    void conviteInvalidoMostraPaginaDeErro() {
        when(equipe.consultar("x")).thenThrow(new IllegalStateException("inválido"));
        assertThat(controller.pagina("x").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.pagina(null).getBody()).contains("Convite inválido ou expirado");
    }
}

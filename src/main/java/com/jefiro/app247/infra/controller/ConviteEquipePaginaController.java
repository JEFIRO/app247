package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipePublicoResponse;
import com.jefiro.app247.infra.service.EquipeService;
import com.jefiro.app247.infra.web.PaginaPublica;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Destino do link do e-mail de convite enquanto não há painel web publicado: mostra o convite
 * e o código para colar em "Recebi um convite" no App 24/7.
 */
@RestController
public class ConviteEquipePaginaController {
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm")
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private final EquipeService equipe;

    public ConviteEquipePaginaController(EquipeService equipe) {
        this.equipe = equipe;
    }

    @GetMapping("/convite-equipe")
    public ResponseEntity<String> pagina(@RequestParam(required = false) String token) {
        ConviteEquipePublicoResponse convite;
        try {
            if (token == null || token.isBlank()) throw new IllegalArgumentException("sem token");
            convite = equipe.consultar(token.trim());
        } catch (RuntimeException invalido) {
            return PaginaPublica.render(HttpStatus.NOT_FOUND, PaginaPublica.Tom.ERRO,
                    "Convite inválido ou expirado",
                    "Este convite já foi usado, foi cancelado ou passou da validade.",
                    "Peça ao administrador da empresa para enviar um convite novo.");
        }
        String papel = convite.papel() == RoleUser.ADMIN ? "Administrador" : "Gerente";
        String extra = """
                <p class="rodape" style="margin-top:8px;border:0;padding:0">Convite para %1$s · válido até %2$s</p>
                <p style="margin-top:24px"><strong>Para aceitar:</strong> abra o App 24/7, toque em
                <strong>Recebi um convite</strong> na tela de entrar e cole este código.</p>
                <code class="codigo" id="codigo">%3$s</code>
                <button type="button" id="copiar">Copiar código</button>
                <script>
                  document.getElementById('copiar').addEventListener('click', async function () {
                    const botao = this;
                    try {
                      await navigator.clipboard.writeText(document.getElementById('codigo').textContent);
                      botao.textContent = 'Código copiado';
                    } catch (e) {
                      const r = document.createRange();
                      r.selectNodeContents(document.getElementById('codigo'));
                      const s = getSelection(); s.removeAllRanges(); s.addRange(r);
                      botao.textContent = 'Selecionado: copie pelo menu';
                    }
                  });
                </script>
                """.formatted(esc(convite.emailMascarado()), esc(DATA.format(convite.expiresAt())),
                esc(token.trim()));
        return PaginaPublica.render(HttpStatus.OK, PaginaPublica.Tom.INFO,
                "Você foi convidado para a equipe",
                convite.empresaNome() + " convidou " + convite.nome()
                        + " para acessar o painel como " + papel + ".",
                "Se você não esperava este convite, pode ignorar este e-mail.", extra);
    }

    private static String esc(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8");
    }
}

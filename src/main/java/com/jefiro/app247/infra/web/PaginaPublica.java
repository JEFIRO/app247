package com.jefiro.app247.infra.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.HtmlUtils;

/**
 * Página HTML mínima, na identidade do App 24/7, para as rotas que o navegador abre
 * direto (callback do Mercado Pago, link de convite). Sem dependências externas.
 */
public final class PaginaPublica {
    public enum Tom { SUCESSO, ERRO, INFO }

    private PaginaPublica() {
    }

    public static ResponseEntity<String> render(HttpStatus status, Tom tom, String titulo,
                                                String mensagem, String rodape) {
        return render(status, tom, titulo, mensagem, rodape, "");
    }

    /** {@code extraHtml} entra sem escape: só passe HTML montado pelo próprio servidor. */
    public static ResponseEntity<String> render(HttpStatus status, Tom tom, String titulo,
                                                String mensagem, String rodape, String extraHtml) {
        String cor = switch (tom) {
            case SUCESSO -> "#3FB950";
            case ERRO -> "#F85149";
            case INFO -> "#58A6FF";
        };
        String icone = switch (tom) {
            case SUCESSO -> "<path d=\"M5 12.5l4.5 4.5L19 7.5\"/>";
            case ERRO -> "<path d=\"M12 7v6\"/><path d=\"M12 17h.01\"/>";
            case INFO -> "<path d=\"M12 11v6\"/><path d=\"M12 7h.01\"/>";
        };
        String html = """
                <!DOCTYPE html>
                <html lang="pt-BR">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>%1$s · App 24/7</title>
                <style>
                  :root { color-scheme: dark; }
                  * { box-sizing: border-box; }
                  body { margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                         padding: 24px; background: #11151C; color: #E6EDF3;
                         font: 16px/1.5 Roboto, system-ui, -apple-system, "Segoe UI", sans-serif; }
                  main { width: 100%%; max-width: 440px; }
                  .marca { font-weight: 800; font-style: italic; font-size: 22px; letter-spacing: -0.5px; margin-bottom: 40px; }
                  .marca span { color: #FF8A1F; }
                  .icone { width: 56px; height: 56px; border-radius: 16px; display: grid; place-items: center;
                           background: color-mix(in srgb, %2$s 16%%, transparent); margin-bottom: 24px; }
                  .icone svg { width: 28px; height: 28px; fill: none; stroke: %2$s; stroke-width: 2.4;
                               stroke-linecap: round; stroke-linejoin: round; }
                  h1 { font-size: 28px; line-height: 1.2; font-weight: 800; font-style: italic; margin: 0 0 12px; }
                  p { margin: 0 0 16px; color: #C9D1D9; }
                  .rodape { margin-top: 32px; padding-top: 16px; border-top: 1px solid #30363D;
                            font-size: 14px; color: #8B949E; }
                  .codigo { display: block; width: 100%%; padding: 14px 16px; margin: 8px 0 12px; border-radius: 12px;
                            background: #161B22; border: 1px solid #30363D; color: #E6EDF3;
                            font: 15px/1.4 ui-monospace, monospace; word-break: break-all; }
                  button { width: 100%%; min-height: 48px; border: 0; border-radius: 24px; background: #58A6FF;
                           color: #0D1117; font: 600 16px Roboto, system-ui, sans-serif; cursor: pointer; }
                  button:focus-visible { outline: 3px solid #E6EDF3; outline-offset: 2px; }
                </style>
                </head>
                <body>
                <main>
                  <div class="marca">24/<span>7</span></div>
                  <div class="icone" aria-hidden="true"><svg viewBox="0 0 24 24">%3$s</svg></div>
                  <h1>%1$s</h1>
                  <p>%4$s</p>
                  %6$s
                  <p class="rodape">%5$s</p>
                </main>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(titulo, "UTF-8"), cor, icone,
                HtmlUtils.htmlEscape(mensagem, "UTF-8"), HtmlUtils.htmlEscape(rodape, "UTF-8"), extraHtml);
        return ResponseEntity.status(status)
                .contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                .header("Cache-Control", "no-store")
                .header("Referrer-Policy", "no-referrer")
                .body(html);
    }
}

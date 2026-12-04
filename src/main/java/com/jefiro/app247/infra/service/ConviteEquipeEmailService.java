package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeEmailRequest;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/** E-mail do convite de funcionário, no mesmo visual dos e-mails do {@link EmailService}. */
@Service
public class ConviteEquipeEmailService {
    public static final String QUEUE = "staff_invitation_email_queue";

    @Autowired
    private JavaMailSender mailSender;

    public void enviar(ConviteEquipeEmailRequest convite) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setTo(convite.email());
        helper.setSubject("Convite para a equipe " + convite.empresaNome() + " - 24/7");
        helper.setText(template(convite), true);
        helper.addInline("logo247", new ClassPathResource("email/logo-247.png"), "image/png");
        mailSender.send(message);
    }

    String template(ConviteEquipeEmailRequest c) {
        String papel = "ADMIN".equals(c.papel()) ? "Administrador" : "Gerente";
        String botao = c.link() == null ? "" : """
                              <tr>
                                <td class="px" style="padding:28px 40px 0;" align="left">
                                  <table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr>
                                    <td style="border-radius:12px;background-color:#0B2A80;">
                                      <a href="{{LINK}}" style="display:inline-block;padding:14px 28px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:16px;line-height:20px;font-weight:600;color:#FFFFFF;text-decoration:none;border-radius:12px;">Aceitar convite</a>
                                    </td>
                                  </tr></table>
                                </td>
                              </tr>
                """.replace("{{LINK}}", EmailService.html(c.link()));
        return """
                <!DOCTYPE html>
                <html lang="pt-BR">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <meta name="color-scheme" content="light dark">
                <meta name="supported-color-schemes" content="light dark">
                <title>Convite para a equipe</title>
                <style>
                  body{margin:0;padding:0;width:100%;-webkit-text-size-adjust:100%;}
                  table{border-collapse:collapse;}
                  @media (max-width:620px){ .px{padding-left:24px !important;padding-right:24px !important;} }
                  @media (prefers-color-scheme:dark){
                    .bg-page{background-color:#12161D !important;}
                    .bg-card{background-color:#171C24 !important;border-color:#3A424E !important;}
                    .bg-well{background-color:#1B212A !important;}
                    .t-ink{color:#E3E8F0 !important;}
                    .t-soft{color:#B4BDCA !important;}
                    .t-brand{color:#D1E4FF !important;}
                  }
                </style>
                </head>
                <body class="bg-page" style="margin:0;padding:0;background-color:#F1F5FC;">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" class="bg-page" style="background-color:#F1F5FC;">
                  <tr>
                    <td align="center" style="padding:40px 12px;">
                      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;">
                        <tr>
                          <td class="bg-card" style="background-color:#FFFFFF;border:1px solid #DDE4EE;border-radius:18px;overflow:hidden;">
                            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                              <tr>
                                <td height="4" style="height:4px;line-height:4px;font-size:0;background-color:#F87000;background-image:linear-gradient(90deg,#F84000 0%,#F87000 55%,#F8B810 100%);">&nbsp;</td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 24px;">
                                  <table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr>
                                    <td valign="middle" style="padding-right:12px;"><img src="cid:logo247" width="72" height="56" alt="24/7" style="display:block;width:72px;height:56px;"></td>
                                    <td valign="middle" class="t-brand" style="font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:20px;line-height:24px;font-weight:800;font-style:italic;color:#0B2A80;">App 24/7</td>
                                  </tr></table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:8px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <h1 class="t-ink" style="margin:0 0 12px;font-size:26px;line-height:32px;font-weight:700;color:#171C24;">Você foi convidado para a equipe</h1>
                                  <p class="t-soft" style="margin:0;font-size:16px;line-height:24px;color:#414855;">Olá, <strong class="t-ink" style="color:#171C24;">{{NOME}}</strong>. A empresa <strong class="t-ink" style="color:#171C24;">{{EMPRESA}}</strong> convidou você para acessar o painel do App 24/7 como <strong class="t-ink" style="color:#171C24;">{{PAPEL}}</strong>.</p>
                                </td>
                              </tr>
                {{BOTAO}}
                              <tr>
                                <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-soft" style="margin:0 0 8px;font-size:14px;line-height:21px;color:#414855;">Se o botão não funcionar, use este código de convite na tela de aceite:</p>
                                  <div class="bg-well t-ink" style="background-color:#F1F5FC;border-radius:10px;padding:12px 14px;font-family:Consolas,Menlo,monospace;font-size:13px;line-height:18px;color:#171C24;word-break:break-all;">{{TOKEN}}</div>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:24px 40px 36px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-soft" style="margin:0;font-size:14px;line-height:21px;color:#414855;">O convite vale até <strong class="t-ink" style="color:#171C24;">{{EXPIRA}}</strong> e só pode ser usado uma vez. Você vai informar seu CPF e criar uma senha; se já tem conta no App 24/7, use a senha atual dela. <strong class="t-ink" style="color:#171C24;">Não esperava este convite?</strong> Ignore este e-mail.</p>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                        <tr>
                          <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:18px;color:#414855;">
                            <p class="t-soft" style="margin:0;">App 24/7 &middot; mercados autônomos em condomínios</p>
                          </td>
                        </tr>
                      </table>
                    </td>
                  </tr>
                </table>
                </body>
                </html>
                """
                .replace("{{BOTAO}}", botao)
                .replace("{{NOME}}", EmailService.html(c.nome()))
                .replace("{{EMPRESA}}", EmailService.html(c.empresaNome()))
                .replace("{{PAPEL}}", papel)
                .replace("{{TOKEN}}", EmailService.html(c.token()))
                .replace("{{EXPIRA}}", EmailService.html(c.expiraEm()));
    }
}

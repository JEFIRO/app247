package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.ValidateCodeRequest;
import com.jefiro.app247.domain.model.dto.ValidateEmailRequest;
import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Service

@RequiredArgsConstructor
public class EmailService {
    private final JavaMailSender mailSender;
    /** Remetente explícito: SES/SendGrid recusam mensagem sem From; no Gmail deve ser a conta ou um alias dela. */
    @Value("${app.mail.from:}")
    String from = "";
    @Value("${app.mail.from-name:24/7}")
    String fromName = "24/7";
    @Value("${spring.mail.username:}")
    String smtpUsername = "";

    public void enviarEmail(ValidateCodeRequest passwordRecovery) throws Exception {

        MimeMessage message = mailSender.createMimeMessage();

        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        aplicarRemetente(helper);

        helper.setTo(passwordRecovery.email());
        helper.setSubject("Recuperação de senha - 24/7");

        helper.setText(gerarTemplate(passwordRecovery), true);
        adicionarLogo(helper);

        mailSender.send(message);
    }

    public void enviarEmail(WelcomeEmailRequest welcome) throws Exception {

        MimeMessage message = mailSender.createMimeMessage();

        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        aplicarRemetente(helper);

        helper.setTo(welcome.email());
        helper.setSubject("Boas Vindas - 24/7");

        helper.setText(gerarTemplateBoasVindas(welcome), true);
        adicionarLogo(helper);

        mailSender.send(message);
    }

    public void enviarEmail(ValidateEmailRequest validateEmailRequest) throws Exception {

        MimeMessage message = mailSender.createMimeMessage();

        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        aplicarRemetente(helper);

        helper.setTo(validateEmailRequest.getEmail());

        helper.setSubject("Valide seu email - 24/7");

        helper.setText(gerarTemplateValidarEmail(validateEmailRequest), true);
        adicionarLogo(helper);

        mailSender.send(message);
    }

    public String gerarTemplate(ValidateCodeRequest recovery) {
        String nome = recovery.nome();
        String email = recovery.email();
        String code = recovery.code();

        return """
                <!DOCTYPE html>
                <html lang="pt-BR" xmlns="http://www.w3.org/1999/xhtml" xmlns:o="urn:schemas-microsoft-com:office:office">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <meta name="x-apple-disable-message-reformatting">
                <meta name="color-scheme" content="light dark">
                <meta name="supported-color-schemes" content="light dark">
                <title>Seu código para redefinir a senha</title>
                <!--[if mso]><style>table,td,p,a,span,h1{font-family:Arial,sans-serif !important;}</style><![endif]-->
                <style>
                  body{margin:0;padding:0;width:100%;-webkit-text-size-adjust:100%;-ms-text-size-adjust:100%;}
                  table{border-collapse:collapse;mso-table-lspace:0;mso-table-rspace:0;}
                  img{border:0;outline:none;text-decoration:none;-ms-interpolation-mode:bicubic;}
                  a[x-apple-data-detectors]{color:inherit !important;text-decoration:none !important;}
                  @media (max-width:620px){
                    .px{padding-left:24px !important;padding-right:24px !important;}
                    .h1{font-size:24px !important;line-height:30px !important;}
                    .code{font-size:34px !important;letter-spacing:8px !important;}
                    .row-label,.row-value{display:block !important;width:100% !important;text-align:left !important;}
                    .row-label{border-bottom:0 !important;padding-bottom:0 !important;}
                    .row-value{padding-top:2px !important;}
                  }
                  @media (prefers-color-scheme:dark){
                    .bg-page{background-color:#12161D !important;}
                    .bg-card{background-color:#171C24 !important;border-color:#3A424E !important;}
                    .bg-well{background-color:#1B212A !important;}
                    .rule{border-color:#3A424E !important;}
                    .t-ink{color:#E3E8F0 !important;}
                    .t-soft{color:#B4BDCA !important;}
                    .t-brand{color:#D1E4FF !important;}
                    .t-code{color:#8DC4FF !important;}
                    .pill{background-color:#123F6E !important;color:#D1E4FF !important;}
                  }
                </style>
                </head>
                <body class="bg-page" style="margin:0;padding:0;background-color:#F1F5FC;">
                <div style="display:none;max-height:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;color:#F1F5FC;opacity:0;">Use o código para criar uma nova senha. Ele vale por 15 minutos.&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;</div>
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" class="bg-page" style="background-color:#F1F5FC;">
                  <tr>
                    <td align="center" style="padding:40px 12px;">
                      <!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
                      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;">
                        <tr>
                          <td class="bg-card" style="background-color:#FFFFFF;border:1px solid #DDE4EE;border-radius:18px;overflow:hidden;">
                            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                              <tr>
                                <td height="4" style="height:4px;line-height:4px;font-size:0;background-color:#F87000;background-image:linear-gradient(90deg,#F84000 0%,#F87000 55%,#F8B810 100%);border-radius:18px 18px 0 0;">&nbsp;</td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 24px;">
                                  <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                                    <tr>
                                      <td valign="middle" style="padding-right:12px;">
                                        <img src="cid:logo247" width="72" height="56" alt="24/7" style="display:block;width:72px;height:56px;">
                                      </td>
                                      <td valign="middle" class="t-brand" style="font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:20px;line-height:24px;font-weight:800;font-style:italic;letter-spacing:-0.5px;color:#0B2A80;">
                                        App 24/7
                                      </td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:0 40px;"><div class="rule" style="border-top:1px solid #DDE4EE;height:0;line-height:0;font-size:0;">&nbsp;</div></td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:32px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <h1 class="h1 t-ink" style="margin:0 0 12px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:28px;line-height:34px;font-weight:700;letter-spacing:-0.5px;color:#171C24;">Redefina sua senha</h1>
                                  <p class="t-soft" style="margin:0;font-size:16px;line-height:24px;color:#414855;">Recebemos um pedido para trocar a senha da sua conta no App 24/7.</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-ink" style="margin:0;font-size:16px;line-height:24px;color:#171C24;">Olá, <strong style="font-weight:600;">{{NOME}}</strong>. Digite o código abaixo na tela de redefinição e escolha uma senha nova.</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 0;">
                                  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                                    <tr>
                                      <td class="bg-well" align="center" style="background-color:#F1F5FC;border-radius:18px;padding:28px 16px 24px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                        <p class="t-soft" style="margin:0 0 12px;font-size:13px;line-height:18px;font-weight:700;letter-spacing:0.3px;color:#414855;">Código de recuperação</p>
                                        <p class="code t-code" style="margin:0 0 16px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:40px;line-height:48px;font-weight:700;letter-spacing:12px;color:#0070D0;font-variant-numeric:tabular-nums;mso-line-height-rule:exactly;">{{CODE}}</p>
                                        <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center">
                                          <tr>
                                            <td class="pill" style="background-color:#E3F0FC;border-radius:999px;padding:6px 14px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:16px;font-weight:700;letter-spacing:0.5px;color:#00539E;">Vale por 15 minutos</td>
                                          </tr>
                                        </table>
                                        <p class="t-soft" style="margin:16px 0 0;font-size:14px;line-height:20px;color:#414855;">Depois de 15 minutos, peça um código novo na mesma tela.</p>
                                      </td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 36px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-soft" style="margin:0;font-size:14px;line-height:21px;color:#414855;"><strong class="t-ink" style="color:#171C24;font-weight:600;">Não foi você?</strong> Ignore este e-mail. Sua senha continua a mesma e nada foi alterado na sua conta. Nunca passe este código para outra pessoa.</p>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                        <tr>
                          <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:18px;color:#414855;" align="left">
                            <p class="t-soft" style="margin:0 0 8px;">Enviado para <span class="t-ink" style="color:#171C24;">{{EMAIL}}</span>. Você recebeu porque alguém pediu para redefinir a senha desta conta.</p>
                            <p class="t-soft" style="margin:0;">App 24/7 &middot; mercados autônomos em condomínios</p>
                          </td>
                        </tr>
                      </table>
                      <!--[if mso]></td></tr></table><![endif]-->
                    </td>
                  </tr>
                </table>
                </body>
                </html>
                """.replace("{{NOME}}", html(nome)).replace("{{CODE}}", html(code)).replace("{{EMAIL}}", html(email));
    }

    /** Data já formatada: a mensagem vai para o Redis como JSON e não depende de tipos java.time. */
    public static WelcomeEmailRequest boasVindas(User usuario) {
        Instant criadoEm = usuario.getCreatedAt() != null ? usuario.getCreatedAt() : Instant.now();
        String dataCadastro = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH'h'mm")
                .withZone(TimePolicy.DISPLAY_ZONE).format(criadoEm);
        return new WelcomeEmailRequest(usuario.getNome(), usuario.getEmail(), dataCadastro);
    }

    public String gerarTemplateBoasVindas(User usuario) {
        return gerarTemplateBoasVindas(boasVindas(usuario));
    }

    public String gerarTemplateBoasVindas(WelcomeEmailRequest welcome) {
        String nome = welcome.nome();
        String email = welcome.email();
        String dataCadastro = welcome.dataCadastro();

        return """
                <!DOCTYPE html>
                <html lang="pt-BR" xmlns="http://www.w3.org/1999/xhtml" xmlns:o="urn:schemas-microsoft-com:office:office">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <meta name="x-apple-disable-message-reformatting">
                <meta name="color-scheme" content="light dark">
                <meta name="supported-color-schemes" content="light dark">
                <title>Sua conta no App 24/7 está pronta</title>
                <!--[if mso]><style>table,td,p,a,span,h1{font-family:Arial,sans-serif !important;}</style><![endif]-->
                <style>
                  body{margin:0;padding:0;width:100%;-webkit-text-size-adjust:100%;-ms-text-size-adjust:100%;}
                  table{border-collapse:collapse;mso-table-lspace:0;mso-table-rspace:0;}
                  img{border:0;outline:none;text-decoration:none;-ms-interpolation-mode:bicubic;}
                  a[x-apple-data-detectors]{color:inherit !important;text-decoration:none !important;}
                  @media (max-width:620px){
                    .px{padding-left:24px !important;padding-right:24px !important;}
                    .h1{font-size:24px !important;line-height:30px !important;}
                    .code{font-size:34px !important;letter-spacing:8px !important;}
                    .row-label,.row-value{display:block !important;width:100% !important;text-align:left !important;}
                    .row-label{border-bottom:0 !important;padding-bottom:0 !important;}
                    .row-value{padding-top:2px !important;}
                  }
                  @media (prefers-color-scheme:dark){
                    .bg-page{background-color:#12161D !important;}
                    .bg-card{background-color:#171C24 !important;border-color:#3A424E !important;}
                    .bg-well{background-color:#1B212A !important;}
                    .rule{border-color:#3A424E !important;}
                    .t-ink{color:#E3E8F0 !important;}
                    .t-soft{color:#B4BDCA !important;}
                    .t-brand{color:#D1E4FF !important;}
                    .t-code{color:#8DC4FF !important;}
                    .pill{background-color:#123F6E !important;color:#D1E4FF !important;}
                  }
                </style>
                </head>
                <body class="bg-page" style="margin:0;padding:0;background-color:#F1F5FC;">
                <div style="display:none;max-height:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;color:#F1F5FC;opacity:0;">Seu cadastro foi concluído. Confira os dados da sua conta.&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;</div>
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" class="bg-page" style="background-color:#F1F5FC;">
                  <tr>
                    <td align="center" style="padding:40px 12px;">
                      <!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
                      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;">
                        <tr>
                          <td class="bg-card" style="background-color:#FFFFFF;border:1px solid #DDE4EE;border-radius:18px;overflow:hidden;">
                            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                              <tr>
                                <td height="4" style="height:4px;line-height:4px;font-size:0;background-color:#F87000;background-image:linear-gradient(90deg,#F84000 0%,#F87000 55%,#F8B810 100%);border-radius:18px 18px 0 0;">&nbsp;</td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 24px;">
                                  <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                                    <tr>
                                      <td valign="middle" style="padding-right:12px;">
                                        <img src="cid:logo247" width="72" height="56" alt="24/7" style="display:block;width:72px;height:56px;">
                                      </td>
                                      <td valign="middle" class="t-brand" style="font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:20px;line-height:24px;font-weight:800;font-style:italic;letter-spacing:-0.5px;color:#0B2A80;">
                                        App 24/7
                                      </td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:0 40px;"><div class="rule" style="border-top:1px solid #DDE4EE;height:0;line-height:0;font-size:0;">&nbsp;</div></td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:32px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <h1 class="h1 t-ink" style="margin:0 0 12px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:28px;line-height:34px;font-weight:700;letter-spacing:-0.5px;color:#171C24;">Sua conta está pronta</h1>
                                  <p class="t-soft" style="margin:0;font-size:16px;line-height:24px;color:#414855;">Seu cadastro no App 24/7 foi concluído e você já pode entrar.</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-ink" style="margin:0;font-size:16px;line-height:24px;color:#171C24;">Olá, <strong style="font-weight:600;">{{NOME}}</strong>. Confira os dados do cadastro:</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:20px 40px 0;">
                                  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" class="rule" style="border-top:1px solid #DDE4EE;border-bottom:1px solid #DDE4EE;">
                                    <tr>
                                      <td class="row-label rule t-soft" valign="top" style="border-bottom:1px solid #DDE4EE;padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:14px;line-height:20px;color:#414855;width:40%;">Nome</td>
                                      <td class="row-value rule t-ink" valign="top" align="right" style="border-bottom:1px solid #DDE4EE;padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:15px;line-height:20px;font-weight:600;color:#171C24;text-align:right;word-break:break-word;font-variant-numeric:tabular-nums;">{{NOME}}</td>
                                    </tr>
                                    <tr>
                                      <td class="row-label rule t-soft" valign="top" style="border-bottom:1px solid #DDE4EE;padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:14px;line-height:20px;color:#414855;width:40%;">E-mail</td>
                                      <td class="row-value rule t-ink" valign="top" align="right" style="border-bottom:1px solid #DDE4EE;padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:15px;line-height:20px;font-weight:600;color:#171C24;text-align:right;word-break:break-word;font-variant-numeric:tabular-nums;">{{EMAIL}}</td>
                                    </tr>
                                    <tr>
                                      <td class="row-label rule t-soft" valign="top" style="padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:14px;line-height:20px;color:#414855;width:40%;">Cadastro em</td>
                                      <td class="row-value rule t-ink" valign="top" align="right" style="padding:14px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:15px;line-height:20px;font-weight:600;color:#171C24;text-align:right;word-break:break-word;font-variant-numeric:tabular-nums;">{{DATA_CADASTRO}}</td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:24px 40px 36px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-soft" style="margin:0;font-size:14px;line-height:21px;color:#414855;"><strong class="t-ink" style="color:#171C24;font-weight:600;">Não reconhece este cadastro?</strong> Fale com o suporte do App 24/7 para que a conta seja revista. Nunca passe sua senha a ninguém, nem por e-mail ou WhatsApp.</p>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                        <tr>
                          <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:18px;color:#414855;" align="left">
                            <p class="t-soft" style="margin:0 0 8px;">Enviado para <span class="t-ink" style="color:#171C24;">{{EMAIL}}</span>. Você recebeu porque uma conta foi criada com este endereço.</p>
                            <p class="t-soft" style="margin:0;">App 24/7 &middot; mercados autônomos em condomínios</p>
                          </td>
                        </tr>
                      </table>
                      <!--[if mso]></td></tr></table><![endif]-->
                    </td>
                  </tr>
                </table>
                </body>
                </html>
                """.replace("{{NOME}}", html(nome)).replace("{{EMAIL}}", html(email)).replace("{{DATA_CADASTRO}}", html(dataCadastro));
    }

    public String gerarTemplateValidarEmail(ValidateEmailRequest email) {
        return """
                <!DOCTYPE html>
                <html lang="pt-BR" xmlns="http://www.w3.org/1999/xhtml" xmlns:o="urn:schemas-microsoft-com:office:office">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <meta name="x-apple-disable-message-reformatting">
                <meta name="color-scheme" content="light dark">
                <meta name="supported-color-schemes" content="light dark">
                <title>Confirme seu e-mail</title>
                <!--[if mso]><style>table,td,p,a,span,h1{font-family:Arial,sans-serif !important;}</style><![endif]-->
                <style>
                  body{margin:0;padding:0;width:100%;-webkit-text-size-adjust:100%;-ms-text-size-adjust:100%;}
                  table{border-collapse:collapse;mso-table-lspace:0;mso-table-rspace:0;}
                  img{border:0;outline:none;text-decoration:none;-ms-interpolation-mode:bicubic;}
                  a[x-apple-data-detectors]{color:inherit !important;text-decoration:none !important;}
                  @media (max-width:620px){
                    .px{padding-left:24px !important;padding-right:24px !important;}
                    .h1{font-size:24px !important;line-height:30px !important;}
                    .code{font-size:34px !important;letter-spacing:8px !important;}
                    .row-label,.row-value{display:block !important;width:100% !important;text-align:left !important;}
                    .row-label{border-bottom:0 !important;padding-bottom:0 !important;}
                    .row-value{padding-top:2px !important;}
                  }
                  @media (prefers-color-scheme:dark){
                    .bg-page{background-color:#12161D !important;}
                    .bg-card{background-color:#171C24 !important;border-color:#3A424E !important;}
                    .bg-well{background-color:#1B212A !important;}
                    .rule{border-color:#3A424E !important;}
                    .t-ink{color:#E3E8F0 !important;}
                    .t-soft{color:#B4BDCA !important;}
                    .t-brand{color:#D1E4FF !important;}
                    .t-code{color:#8DC4FF !important;}
                    .pill{background-color:#123F6E !important;color:#D1E4FF !important;}
                  }
                </style>
                </head>
                <body class="bg-page" style="margin:0;padding:0;background-color:#F1F5FC;">
                <div style="display:none;max-height:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;color:#F1F5FC;opacity:0;">Seu código de verificação do App 24/7. Ele vale por 15 minutos.&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;&#8199;&#847;</div>
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" class="bg-page" style="background-color:#F1F5FC;">
                  <tr>
                    <td align="center" style="padding:40px 12px;">
                      <!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
                      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;">
                        <tr>
                          <td class="bg-card" style="background-color:#FFFFFF;border:1px solid #DDE4EE;border-radius:18px;overflow:hidden;">
                            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                              <tr>
                                <td height="4" style="height:4px;line-height:4px;font-size:0;background-color:#F87000;background-image:linear-gradient(90deg,#F84000 0%,#F87000 55%,#F8B810 100%);border-radius:18px 18px 0 0;">&nbsp;</td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 24px;">
                                  <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                                    <tr>
                                      <td valign="middle" style="padding-right:12px;">
                                        <img src="cid:logo247" width="72" height="56" alt="24/7" style="display:block;width:72px;height:56px;">
                                      </td>
                                      <td valign="middle" class="t-brand" style="font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:20px;line-height:24px;font-weight:800;font-style:italic;letter-spacing:-0.5px;color:#0B2A80;">
                                        App 24/7
                                      </td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:0 40px;"><div class="rule" style="border-top:1px solid #DDE4EE;height:0;line-height:0;font-size:0;">&nbsp;</div></td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:32px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <h1 class="h1 t-ink" style="margin:0 0 12px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:28px;line-height:34px;font-weight:700;letter-spacing:-0.5px;color:#171C24;">Confirme seu e-mail</h1>
                                  <p class="t-soft" style="margin:0;font-size:16px;line-height:24px;color:#414855;">Falta só um passo: mostrar que este endereço é seu.</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-ink" style="margin:0;font-size:16px;line-height:24px;color:#171C24;">Olá, <strong style="font-weight:600;">{{NOME}}</strong>. Digite o código abaixo na tela de verificação para ativar sua conta.</p>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 0;">
                                  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
                                    <tr>
                                      <td class="bg-well" align="center" style="background-color:#F1F5FC;border-radius:18px;padding:28px 16px 24px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                        <p class="t-soft" style="margin:0 0 12px;font-size:13px;line-height:18px;font-weight:700;letter-spacing:0.3px;color:#414855;">Código de verificação</p>
                                        <p class="code t-code" style="margin:0 0 16px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:40px;line-height:48px;font-weight:700;letter-spacing:12px;color:#0070D0;font-variant-numeric:tabular-nums;mso-line-height-rule:exactly;">{{CODE}}</p>
                                        <table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center">
                                          <tr>
                                            <td class="pill" style="background-color:#E3F0FC;border-radius:999px;padding:6px 14px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:16px;font-weight:700;letter-spacing:0.5px;color:#00539E;">Vale por 15 minutos</td>
                                          </tr>
                                        </table>
                                        <p class="t-soft" style="margin:16px 0 0;font-size:14px;line-height:20px;color:#414855;">Depois de 15 minutos, peça um código novo na mesma tela.</p>
                                      </td>
                                    </tr>
                                  </table>
                                </td>
                              </tr>
                              <tr>
                                <td class="px" style="padding:28px 40px 36px;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;">
                                  <p class="t-soft" style="margin:0;font-size:14px;line-height:21px;color:#414855;"><strong class="t-ink" style="color:#171C24;font-weight:600;">Não pediu este código?</strong> Ignore este e-mail. A conta só é ativada quando o código é confirmado.</p>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                        <tr>
                          <td class="px" style="padding:24px 40px 0;font-family:Roboto,'Segoe UI',Helvetica,Arial,sans-serif;font-size:12px;line-height:18px;color:#414855;" align="left">
                            <p class="t-soft" style="margin:0 0 8px;">Enviado para <span class="t-ink" style="color:#171C24;">{{EMAIL}}</span>. Você recebeu porque este endereço foi informado num cadastro do App 24/7.</p>
                            <p class="t-soft" style="margin:0;">App 24/7 &middot; mercados autônomos em condomínios</p>
                          </td>
                        </tr>
                      </table>
                      <!--[if mso]></td></tr></table><![endif]-->
                    </td>
                  </tr>
                </table>
                </body>
                </html>
                """
                .replace("{{NOME}}", html(email.getNome()))
                .replace("{{CODE}}", html(email.getCode()))
                .replace("{{EMAIL}}", html(email.getEmail()));
    }

    /** {@code app.mail.from} vazio (SMTP_FROM="" no compose) cai na conta SMTP; sem nenhum dos dois, não define From. */
    public void aplicarRemetente(MimeMessageHelper helper) throws Exception {
        String address = from != null && !from.isBlank() ? from.trim()
                : smtpUsername != null && !smtpUsername.isBlank() ? smtpUsername.trim() : null;
        if (address != null) {
            String name = fromName == null || fromName.isBlank() ? null : fromName.trim();
            if (name == null) helper.setFrom(address); else helper.setFrom(address, name);
        }
    }

    /** O HTML aponta para cid:logo247; precisa vir depois do setText. */
    private static void adicionarLogo(MimeMessageHelper helper) throws Exception {
        helper.addInline("logo247", new ClassPathResource("email/logo-247.png"), "image/png");
    }

    /** Campos vêm de cadastro público: sem escape, o nome injetaria HTML/links no e-mail enviado pelo SMTP da empresa. */
    static String html(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }
}

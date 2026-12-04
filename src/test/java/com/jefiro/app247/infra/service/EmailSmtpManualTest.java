package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.dto.ValidateCodeRequest;
import com.jefiro.app247.domain.model.dto.ValidateEmailRequest;
import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

/**
 * Envio real pelos três templates, para conferir layout e logo num cliente de e-mail.
 * Só roda com {@code SMTP_MANUAL_TO} definido, além de SMTP_HOST/PORT/USERNAME/PASSWORD:
 * <pre>SMTP_MANUAL_TO=voce@exemplo.com ./mvnw test -Dtest=EmailSmtpManualTest</pre>
 */
@EnabledIfEnvironmentVariable(named = "SMTP_MANUAL_TO", matches = ".+@.+")
class EmailSmtpManualTest {

    @Test
    void enviaOsTresEmailsDeVerdade() throws Exception {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(System.getenv().getOrDefault("SMTP_HOST", "smtp.gmail.com"));
        sender.setPort(Integer.parseInt(System.getenv().getOrDefault("SMTP_PORT", "587")));
        sender.setUsername(System.getenv("SMTP_USERNAME"));
        sender.setPassword(System.getenv("SMTP_PASSWORD"));
        Properties props = sender.getJavaMailProperties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");

        EmailService service = new EmailService(sender);
        service.from = System.getenv().getOrDefault("SMTP_FROM", "");
        service.fromName = System.getenv().getOrDefault("SMTP_FROM_NAME", "24/7");
        service.smtpUsername = System.getenv().getOrDefault("SMTP_USERNAME", "");

        String to = System.getenv("SMTP_MANUAL_TO");
        service.enviarEmail(new ValidateEmailRequest(to, "Teste Validação", "123456"));
        service.enviarEmail(new ValidateCodeRequest("654321", "52998224725", to, "Teste Recuperação"));
        service.enviarEmail(new WelcomeEmailRequest("Teste Boas-vindas", to, "04/12/2026 às 10h00"));
    }
}

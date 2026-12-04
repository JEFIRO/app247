package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.dto.ValidateCodeRequest;
import com.jefiro.app247.domain.model.dto.ValidateEmailRequest;
import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Monta a mensagem MIME real (sem rede) e confere o que o servidor SMTP receberia. */
class EmailServiceMimeTest {

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final EmailService service = new EmailService(mailSender);

    EmailServiceMimeTest() {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private MimeMessage enviada() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage message = captor.getValue();
        try {
            message.saveChanges();
            return new MimeMessage(Session.getInstance(new Properties()),
                    new java.io.ByteArrayInputStream(bytes(message)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] bytes(MimeMessage message) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        message.writeTo(out);
        return out.toByteArray();
    }

    private static void partes(Part part, List<Part> todas) throws Exception {
        todas.add(part);
        if (part.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart child = multipart.getBodyPart(i);
                partes(child, todas);
            }
        }
    }

    private static void confereHtmlELogo(MimeMessage message) throws Exception {
        List<Part> todas = new ArrayList<>();
        partes(message, todas);

        Part html = todas.stream().filter(p -> {
            try { return p.isMimeType("text/html"); } catch (Exception e) { return false; }
        }).findFirst().orElseThrow();
        assertThat((String) html.getContent()).contains("src=\"cid:logo247\"");

        Part logo = todas.stream().filter(p -> {
            try { return p.isMimeType("image/png"); } catch (Exception e) { return false; }
        }).findFirst().orElseThrow();
        assertThat(((jakarta.mail.internet.MimePart) logo).getContentID()).isEqualTo("<logo247>");
        assertThat(logo.getDisposition()).isEqualToIgnoringCase(Part.INLINE);
        byte[] esperado = new ClassPathResource("email/logo-247.png").getContentAsByteArray();
        assertThat(logo.getInputStream().readAllBytes()).isEqualTo(esperado);
    }

    @Test
    void validacaoSaiComRemetenteConfiguradoHtmlELogoInline() throws Exception {
        service.from = "nao-responda@exemplo.test";
        service.fromName = "24/7";

        service.enviarEmail(new ValidateEmailRequest("ana@example.test", "Ana", "123456"));

        MimeMessage message = enviada();
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("nao-responda@exemplo.test");
        assertThat(from.getPersonal()).isEqualTo("24/7");
        assertThat(message.getAllRecipients()).extracting(Object::toString).containsExactly("ana@example.test");
        assertThat(message.getSubject()).isEqualTo("Valide seu email - 24/7");
        confereHtmlELogo(message);
    }

    @Test
    void semSmtpFromUsaAContaSmtpComoRemetente() throws Exception {
        service.from = "";
        service.smtpUsername = "conta@exemplo.test";

        service.enviarEmail(new ValidateCodeRequest("123456", "52998224725", "ana@example.test", "Ana"));

        MimeMessage message = enviada();
        assertThat(((InternetAddress) message.getFrom()[0]).getAddress()).isEqualTo("conta@exemplo.test");
        assertThat(message.getSubject()).isEqualTo("Recuperação de senha - 24/7");
        confereHtmlELogo(message);
    }

    @Test
    void boasVindasSaiComHtmlELogo() throws Exception {
        service.from = "nao-responda@exemplo.test";

        service.enviarEmail(new WelcomeEmailRequest("Ana", "ana@example.test", "18/10/2026 às 09h00"));

        MimeMessage message = enviada();
        assertThat(message.getSubject()).isEqualTo("Boas Vindas - 24/7");
        confereHtmlELogo(message);
    }

    @Test
    void semNenhumRemetenteConfiguradoNaoDefineFrom() throws Exception {
        service.from = "";
        service.smtpUsername = "";

        service.enviarEmail(new WelcomeEmailRequest("Ana", "ana@example.test", "18/10/2026 às 09h00"));

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        assertThat(captor.getValue().getFrom()).isNull();
    }
}

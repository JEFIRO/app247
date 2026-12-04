package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class EmailWorkerTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ListOperations<String, Object> list = mock(ListOperations.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, Object> values = mock(ValueOperations.class);
    private final EmailService sender = mock(EmailService.class);
    private final EmailWorker worker = new EmailWorker();

    EmailWorkerTest() {
        worker.redisTemplate = redis;
        worker.sender = sender;
        when(redis.opsForList()).thenReturn(list);
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    void naSubidaDevolveParaAFilaTudoQueFicouEmProcessing() {
        when(list.rightPopAndLeftPush("recovery_queue:processing", "recovery_queue"))
                .thenReturn("a", "b", null);

        worker.recoverProcessing();

        verify(list, times(3)).rightPopAndLeftPush("recovery_queue:processing", "recovery_queue");
        verify(list).rightPopAndLeftPush("email_validation_queue:processing", "email_validation_queue");
        verify(list).rightPopAndLeftPush("welcome_email_queue:processing", "welcome_email_queue");
    }

    @Test
    void terceiraFalhaVaiParaDlqComTtlDeSeteDias() throws Exception {
        WelcomeEmailRequest msg = new WelcomeEmailRequest("Ana", "ana@example.test", "18/10/2026 às 09h00");
        when(list.rightPopAndLeftPush("welcome_email_queue", "welcome_email_queue:processing")).thenReturn(msg);
        when(values.increment(anyString())).thenReturn(3L);
        doThrow(new IllegalStateException("smtp fora")).when(sender).enviarEmail(any(WelcomeEmailRequest.class));

        worker.welcome();

        verify(list).leftPush("welcome_email_queue:dlq", msg);
        verify(redis).expire("welcome_email_queue:dlq", Duration.ofDays(7));
        verify(list, never()).leftPush("welcome_email_queue", msg);
    }

    @Test
    void mensagemDeTipoInvalidoVaiParaDlqComTtl() {
        when(list.rightPopAndLeftPush("recovery_queue", "recovery_queue:processing")).thenReturn("lixo");

        worker.processQueue();

        verify(list).leftPush("recovery_queue:dlq", "lixo");
        verify(redis).expire(eq("recovery_queue:dlq"), eq(Duration.ofDays(7)));
    }
}

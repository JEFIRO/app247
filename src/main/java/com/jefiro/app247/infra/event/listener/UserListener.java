package com.jefiro.app247.infra.event.listener;

import com.jefiro.app247.infra.event.UserCreatedEvent;
import com.jefiro.app247.infra.service.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Enfileira o e-mail de boas-vindas só depois do commit (cadastro desfeito não envia nada);
 * o envio e as novas tentativas ficam com o {@code EmailWorker}.
 */
@Component
public class UserListener {
    public static final String WELCOME_QUEUE = "welcome_email_queue";
    private static final Logger log = LoggerFactory.getLogger(UserListener.class);

    @Autowired
    RedisTemplate<String, Object> redisTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handle(UserCreatedEvent event) {
        try {
            redisTemplate.opsForList().leftPush(WELCOME_QUEUE, EmailService.boasVindas(event.user()));
        } catch (RuntimeException e) {
            // O usuário já foi gravado: a falha da fila não pode virar erro do cadastro.
            log.error("[EMAIL] operation=ENQUEUE_WELCOME status=FAILED userId={}", event.user().getIdUser(), e);
        }
    }
}

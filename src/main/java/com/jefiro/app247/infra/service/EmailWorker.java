package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.dto.ValidateCodeRequest;

import com.jefiro.app247.domain.model.dto.ValidateEmailRequest;
import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import com.jefiro.app247.infra.event.listener.UserListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

@Service
@ConditionalOnProperty(name = "app247.workers.enabled", havingValue = "true", matchIfMissing = true)
public class EmailWorker {
    private static final Logger log = LoggerFactory.getLogger(EmailWorker.class);
    private static final int MAX_ATTEMPTS = 3;
    static final String RECOVERY_QUEUE = "recovery_queue";
    static final String VALIDATION_QUEUE = "email_validation_queue";
    static final List<String> QUEUES = List.of(RECOVERY_QUEUE, VALIDATION_QUEUE, UserListener.WELCOME_QUEUE,
            ConviteEquipeEmailService.QUEUE);
    @Autowired
    RedisTemplate<String, Object> redisTemplate;
    @Autowired
    EmailService sender;
    /** A DLQ guarda nome, e-mail, CPF e código: some sozinha após este prazo sem novas falhas. */
    @Value("${app.email.dlq-ttl:P7D}")
    Duration dlqTtl = Duration.ofDays(7);

    /**
     * Mensagem retirada da fila e não concluída (reinício durante o envio) fica em {@code :processing}.
     * Na subida ela volta para a fila. Pressupõe uma única instância consumindo as filas de e-mail:
     * com várias, uma mensagem em envio por outra instância poderia ser enviada duas vezes.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverProcessing() {
        for (String queue : QUEUES) {
            int recovered = 0;
            while (redisTemplate.opsForList().rightPopAndLeftPush(queue + ":processing", queue) != null) {
                recovered++;
            }
            if (recovered > 0) {
                log.warn("Mensagens de e-mail recuperadas de processing: queue={}, count={}", queue, recovered);
            }
        }
    }

    @Scheduled(fixedDelay = 2000)
    public void processQueue() {
        process(RECOVERY_QUEUE, ValidateCodeRequest.class,
                request -> sender.enviarEmail(request));
    }

    @Scheduled(fixedDelay = 2000)
    public void sender() {
        process(VALIDATION_QUEUE, ValidateEmailRequest.class,
                request -> sender.enviarEmail(request));
    }

    @Scheduled(fixedDelay = 2000)
    public void welcome() {
        process(UserListener.WELCOME_QUEUE, WelcomeEmailRequest.class,
                request -> sender.enviarEmail(request));
    }

    @Autowired
    ConviteEquipeEmailService conviteEquipeEmail;

    @Scheduled(fixedDelay = 2000)
    public void conviteEquipe() {
        process(ConviteEquipeEmailService.QUEUE, com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeEmailRequest.class,
                request -> conviteEquipeEmail.enviar(request));
    }

    private <T> void process(String queue, Class<T> type, ThrowingConsumer<T> action) {
        String processingQueue = queue + ":processing";
        String deadLetterQueue = queue + ":dlq";
        Object raw = redisTemplate.opsForList().rightPopAndLeftPush(queue, processingQueue);
        if (raw == null) return;

        if (!type.isInstance(raw)) {
            redisTemplate.opsForList().remove(processingQueue, 1, raw);
            pushDeadLetter(deadLetterQueue, raw);
            log.error("Mensagem de tipo inválido enviada para DLQ: queue={}, type={}",
                    queue, raw.getClass().getName());
            return;
        }

        String retryKey = queue + ":retry:" + Integer.toUnsignedString(raw.hashCode(), 16);
        try {
            action.accept(type.cast(raw));
            redisTemplate.opsForList().remove(processingQueue, 1, raw);
            redisTemplate.delete(retryKey);
        } catch (Exception e) {
            Long attempts = redisTemplate.opsForValue().increment(retryKey);
            redisTemplate.expire(retryKey, Duration.ofHours(24));
            redisTemplate.opsForList().remove(processingQueue, 1, raw);
            if (attempts != null && attempts >= MAX_ATTEMPTS) {
                pushDeadLetter(deadLetterQueue, raw);
                redisTemplate.delete(retryKey);
                log.error("Mensagem de e-mail enviada para DLQ: queue={}, attempts={}", queue, attempts);
            } else {
                redisTemplate.opsForList().leftPush(queue, raw);
                log.warn("Falha temporária no envio de e-mail: queue={}, attempt={}", queue, attempts, e);
            }
        }
    }

    /** Redis não expira itens de lista: o TTL vale para a DLQ inteira e renova a cada nova falha. */
    private void pushDeadLetter(String deadLetterQueue, Object raw) {
        redisTemplate.opsForList().leftPush(deadLetterQueue, raw);
        redisTemplate.expire(deadLetterQueue, dlqTtl);
    }

    @FunctionalInterface
    private interface ThrowingConsumer<T> {
        void accept(T value) throws Exception;
    }
}

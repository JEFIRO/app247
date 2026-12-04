package com.jefiro.app247.infra.event.listener;

import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.WelcomeEmailRequest;
import com.jefiro.app247.infra.event.UserCreatedEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class UserListenerTest {

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ListOperations<String, Object> list = mock(ListOperations.class);
    private final UserListener listener = new UserListener();

    UserListenerTest() {
        listener.redisTemplate = redis;
        when(redis.opsForList()).thenReturn(list);
    }

    private static User usuario() {
        User user = new User();
        user.setIdUser("u-1");
        user.setNome("Ana");
        user.setEmail("ana@example.test");
        user.setSenha("hash-que-nao-pode-ir-para-a-fila");
        user.setCreatedAt(Instant.parse("2026-10-18T12:00:00Z"));
        return user;
    }

    @Test
    void enfileiraSoOsDadosDoEmail() {
        listener.handle(new UserCreatedEvent(usuario()));

        ArgumentCaptor<Object> msg = ArgumentCaptor.forClass(Object.class);
        verify(list).leftPush(eq(UserListener.WELCOME_QUEUE), msg.capture());
        assertThat(msg.getValue()).isEqualTo(
                new WelcomeEmailRequest("Ana", "ana@example.test", "18/10/2026 às 09h00"));
    }

    @Test
    void falhaDoRedisNaoQuebraOCadastro() {
        when(list.leftPush(any(), any())).thenThrow(new RedisConnectionFailureException("down"));

        assertThatCode(() -> listener.handle(new UserCreatedEvent(usuario()))).doesNotThrowAnyException();
    }

    @Test
    void mensagemSobreviveAoSerializerDoRedis() {
        RedisSerializer<Object> json = RedisSerializer.json();
        WelcomeEmailRequest original = new WelcomeEmailRequest("Ana", "ana@example.test", "18/10/2026 às 09h00");

        assertThat(json.deserialize(json.serialize(original))).isEqualTo(original);
    }
}

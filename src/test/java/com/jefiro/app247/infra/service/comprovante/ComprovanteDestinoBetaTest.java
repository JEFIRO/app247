package com.jefiro.app247.infra.service.comprovante;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Destino do comprovante (teste beta de 07/12/2026, item 6). */
class ComprovanteDestinoBetaTest {

    @ParameterizedTest(name = "WhatsApp recusa {0}")
    @ValueSource(strings = {"(00) 0000-0000", "(00) 99999-9999", "(11) 1111-1111", "(20) 98765-4321",
            "(11) 88765-4321", "5500987654321"})
    void telefoneImpossivel(String telefone) {
        assertThatThrownBy(() -> ComprovanteService.DeliveryChannel.WHATSAPP.normalize(telefone))
                .isInstanceOf(ApiBusinessException.class);
    }

    @ParameterizedTest(name = "WhatsApp aceita {0}")
    @CsvSource({"(75) 99999-9999,5575999999999", "(11) 98765-4321,5511987654321",
            "(71) 3333-4444,557133334444", "+55 21 99876-5432,5521998765432"})
    void telefoneValido(String telefone, String esperado) {
        assertThat(ComprovanteService.DeliveryChannel.WHATSAPP.normalize(telefone)).isEqualTo(esperado);
    }

    @ParameterizedTest(name = "E-mail recusa {0}")
    @ValueSource(strings = {"a@b.c", "cliente@gmail..com", ".cliente@gmail.com", "cliente.@gmail.com",
            "cli..ente@gmail.com", "cliente@-gmail.com", "cliente@gmail", "cliente@gmail.c0m"})
    void emailImpossivel(String email) {
        assertThatThrownBy(() -> ComprovanteService.DeliveryChannel.EMAIL.normalize(email))
                .isInstanceOf(ApiBusinessException.class);
    }

    @ParameterizedTest(name = "E-mail aceita {0}")
    @ValueSource(strings = {"cliente@gmail.com", "Maria.Silva+compras@empresa.com.br", "a_b-c@sub.dominio.io"})
    void emailValido(String email) {
        assertThat(ComprovanteService.DeliveryChannel.EMAIL.normalize(email)).isEqualTo(email.toLowerCase());
    }
}

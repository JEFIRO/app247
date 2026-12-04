package com.jefiro.app247.infra.validation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentoBrTest {

    @Test
    void aceitaCpfComDigitosCorretosComOuSemMascara() {
        assertThat(DocumentoBr.cpfValido("52998224725")).isTrue();
        assertThat(DocumentoBr.cpfValido("529.982.247-25")).isTrue();
    }

    @Test
    void recusaCpfComDigitoErradoOuRepetido() {
        assertThat(DocumentoBr.cpfValido("52998224724")).isFalse();
        assertThat(DocumentoBr.cpfValido("11111111111")).isFalse();
        assertThat(DocumentoBr.cpfValido("1234567890")).isFalse();
        assertThat(DocumentoBr.cpfValido(null)).isFalse();
    }

    @Test
    void aceitaCnpjNumericoEAlfanumerico() {
        assertThat(DocumentoBr.cnpjValido("11222333000181")).isTrue();
        assertThat(DocumentoBr.cnpjValido("11.222.333/0001-81")).isTrue();
        // Exemplo da Receita Federal para o CNPJ alfanumérico.
        assertThat(DocumentoBr.cnpjValido("12.ABC.345/01DE-35")).isTrue();
    }

    @Test
    void recusaCnpjComDigitoErradoOuRepetido() {
        assertThat(DocumentoBr.cnpjValido("11222333000182")).isFalse();
        assertThat(DocumentoBr.cnpjValido("12345678000199")).isFalse();
        assertThat(DocumentoBr.cnpjValido("00000000000000")).isFalse();
        assertThat(DocumentoBr.cnpjValido("1122233300018")).isFalse();
        assertThat(DocumentoBr.cnpjValido(null)).isFalse();
    }

    @Test
    void anotacaoDeixaVazioParaONotBlank() {
        var cnpj = new CnpjValido.Validator();
        assertThat(cnpj.isValid(null, null)).isTrue();
        assertThat(cnpj.isValid("", null)).isTrue();
        assertThat(cnpj.isValid("12345678000199", null)).isFalse();
        assertThat(new CpfValido.Validator().isValid("12345678901", null)).isFalse();
    }
}

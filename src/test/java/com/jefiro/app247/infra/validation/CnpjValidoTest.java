package com.jefiro.app247.infra.validation;

import com.jefiro.app247.domain.model.dto.CondominioRequest;
import com.jefiro.app247.domain.model.dto.EmpresaRequest;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/** CNPJ de teste (só zeros): só passa na Empresa e com a configuração ligada. */
class CnpjValidoTest {
    private static final String ZEROS = "00000000000000";

    @Test
    void cnpjDeTesteValeNaEmpresaQuandoHabilitado() {
        comValidador(true, validator -> {
            assertThat(erros(validator, empresa(ZEROS))).isZero();
            // Outros CNPJs continuam passando pelos dígitos verificadores.
            assertThat(erros(validator, empresa("11111111111111"))).isEqualTo(1);
            assertThat(erros(validator, empresa("11222333000181"))).isZero();
            // No Condomínio o CNPJ de teste não vale.
            assertThat(validator.validate(new CondominioRequest("Alpha", ZEROS, null))
                    .stream().filter(v -> v.getPropertyPath().toString().equals("cnpj")).count()).isEqualTo(1);
        });
    }

    @Test
    void cnpjDeTesteRecusadoQuandoDesligado() {
        comValidador(false, validator -> assertThat(erros(validator, empresa(ZEROS))).isEqualTo(1));
    }

    private static long erros(Validator validator, EmpresaRequest request) {
        return validator.validate(request).stream()
                .filter(v -> v.getPropertyPath().toString().equals("cnpj")).count();
    }

    /** Validador montado como o Spring monta o da aplicação, com @Value nos validadores. */
    private static void comValidador(boolean habilitado, Consumer<Validator> uso) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("teste",
                    Map.of("app.cadastro.cnpj-teste.enabled", String.valueOf(habilitado))));
            context.registerBean(LocalValidatorFactoryBean.class);
            context.refresh();
            uso.accept(context.getBean(LocalValidatorFactoryBean.class));
        }
    }

    private static EmpresaRequest empresa(String cnpj) {
        return new EmpresaRequest("Empresa A", "Empresa A", cnpj, "contato@empresa.com", "71999999999",
                "40000000", "Rua A", "1", "Centro", "Salvador", "BA");
    }
}

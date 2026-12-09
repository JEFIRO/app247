package com.jefiro.app247.infra.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import org.springframework.beans.factory.annotation.Value;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * CNPJ com dígitos verificadores corretos, com ou sem máscara. Vazio ou nulo
 * vale: a obrigatoriedade fica com {@code @NotBlank}.
 *
 * <p>Com {@link #aceitaTeste()}, o CNPJ só com zeros também vale, mas apenas
 * quando {@code app.cadastro.cnpj-teste.enabled} está ligado (desligado em
 * produção). Serve para cadastrar empresas de teste sem um CNPJ real.
 */
@Documented
@Constraint(validatedBy = CnpjValido.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface CnpjValido {
    String message() default "CNPJ inválido. Confira os números digitados.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** Aceita o CNPJ de teste (só zeros) quando a configuração permite. */
    boolean aceitaTeste() default false;

    String CNPJ_TESTE = "00000000000000";

    class Validator implements ConstraintValidator<CnpjValido, String> {
        /** Injetado pelo Spring; fora dele (validador puro) fica desligado. */
        @Value("${app.cadastro.cnpj-teste.enabled:false}")
        private boolean cnpjTesteHabilitado;

        private boolean aceitaTeste;

        @Override
        public void initialize(CnpjValido annotation) {
            aceitaTeste = annotation.aceitaTeste();
        }

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null || value.isBlank()) return true;
            if (aceitaTeste && cnpjTesteHabilitado && CNPJ_TESTE.equals(DocumentoBr.normalizar(value))) {
                return true;
            }
            return DocumentoBr.cnpjValido(value);
        }
    }
}

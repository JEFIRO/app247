package com.jefiro.app247.infra.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

/**
 * Texto sem tags HTML. O Terminal exibe nomes em QLabel, que interpreta HTML sozinho quando o
 * texto parece ter marcação: um produto chamado {@code <h1>GRÁTIS</h1>} mudaria a tela do
 * cliente (teste beta de 07/12/2026, item 20). Sinais soltos como "a < b" continuam valendo.
 * Vazio ou nulo vale: a obrigatoriedade fica com {@code @NotBlank}.
 */
@Documented
@Constraint(validatedBy = SemMarcacaoHtml.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface SemMarcacaoHtml {
    String message() default "O texto não pode conter marcação HTML.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** Tag de abertura, fechamento, comentário ou declaração: {@code <h1>}, {@code </b>}, {@code <!--}. */
    Pattern TAG = Pattern.compile("<\\s*/?\\s*[A-Za-z!?][^>]*>");

    class Validator implements ConstraintValidator<SemMarcacaoHtml, String> {
        public static boolean contemMarcacao(String texto) {
            return texto != null && TAG.matcher(texto).find();
        }

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return !contemMarcacao(value);
        }
    }
}

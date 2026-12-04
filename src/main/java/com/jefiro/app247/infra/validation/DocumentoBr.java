package com.jefiro.app247.infra.validation;

/**
 * Dígitos verificadores de CPF e CNPJ (módulo 11).
 *
 * <p>O CNPJ aceita o formato alfanumérico da Receita (IN RFB 2.229/2024): as 12
 * primeiras posições podem ser letras maiúsculas e cada caractere vale o seu
 * código ASCII menos 48, o que mantém o cálculo dos CNPJs só numéricos.
 */
public final class DocumentoBr {
    private DocumentoBr() {}

    /** Remove máscara e espaços; letras viram maiúsculas (CNPJ alfanumérico). */
    public static String normalizar(String value) {
        return value == null ? "" : value.replaceAll("[^0-9A-Za-z]", "").toUpperCase();
    }

    public static boolean cpfValido(String value) {
        String cpf = value == null ? "" : value.replaceAll("\\D", "");
        if (!cpf.matches("\\d{11}") || cpf.chars().distinct().count() == 1) return false;
        return digitoCpf(cpf, 9) == cpf.charAt(9) - '0' && digitoCpf(cpf, 10) == cpf.charAt(10) - '0';
    }

    public static boolean cnpjValido(String value) {
        String cnpj = normalizar(value);
        if (!cnpj.matches("[0-9A-Z]{12}\\d{2}") || cnpj.chars().distinct().count() == 1) return false;
        return digitoCnpj(cnpj, 12) == cnpj.charAt(12) - '0' && digitoCnpj(cnpj, 13) == cnpj.charAt(13) - '0';
    }

    private static int digitoCpf(String cpf, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) sum += (cpf.charAt(i) - '0') * (length + 1 - i);
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }

    /** Pesos 2..9 da direita para a esquerda, recomeçando em 2. */
    private static int digitoCnpj(String cnpj, int length) {
        int sum = 0;
        int weight = 2;
        for (int i = length - 1; i >= 0; i--) {
            sum += (cnpj.charAt(i) - '0') * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }
}

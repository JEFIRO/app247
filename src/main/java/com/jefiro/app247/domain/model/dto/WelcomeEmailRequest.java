package com.jefiro.app247.domain.model.dto;

/** Mensagem da fila {@code welcome_email_queue}: só os dados do e-mail, nunca a entidade {@code User}. */
public record WelcomeEmailRequest(String nome, String email, String dataCadastro) {
}

package com.rhrosa.automation.mail;

/** E-mail transacional em texto puro (verificação de cadastro, redefinição de senha, aviso ao paciente). */
public record MailMessage(String to, String subject, String text) {
}

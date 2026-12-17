package com.rhrosa.automation.mail;

/** Textos dos e-mails de conta. Sem senha, sem dado de saúde: a caixa de entrada pode ser vista por outras pessoas. */
public final class MailTemplates {

	private MailTemplates() {
	}

	public static MailMessage emailVerification(String to, String name, String link) {
		return new MailMessage(to, "Confirme seu e-mail", "Olá, " + name + "!\n\nConfirme seu e-mail para concluir o cadastro:\n"
				+ link + "\n\nO link vale por 24 horas. Se não foi você, ignore esta mensagem.");
	}

	public static MailMessage passwordReset(String to, String link) {
		return new MailMessage(to, "Redefinir a sua senha", "Use este link para escolher uma senha nova:\n" + link
				+ "\n\nO link vale por 1 hora e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta "
				+ "mensagem: a sua senha continua a mesma.");
	}
}

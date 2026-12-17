package com.rhrosa.automation.mail;

/** Textos dos e-mails de conta. Sem senha, sem dado de saúde: a caixa de entrada pode ser vista por outras pessoas. */
public final class MailTemplates {

	private MailTemplates() {
	}

	public static MailMessage emailVerification(String to, String name, String link) {
		return new MailMessage(to, "Confirme seu e-mail", "Olá, " + name + "!\n\nConfirme seu e-mail para concluir o cadastro:\n"
				+ link + "\n\nO link vale por 24 horas. Se não foi você, ignore esta mensagem.");
	}

	/** Depois de confirmar o e-mail. Sem senha, sem link de acesso: só o endereço do painel. */
	public static MailMessage welcome(String to, String name, String panelLink) {
		return new MailMessage(to, "Bem-vindo(a) à Visão Psi", "Olá, " + name + "!\n\nSeu e-mail foi confirmado e a sua conta está ativa.\n"
				+ "Acesse o painel quando quiser:\n" + panelLink + "\n\nSe precisar de ajuda, é só responder esta mensagem.");
	}

	public static MailMessage passwordReset(String to, String link) {
		return new MailMessage(to, "Redefinir a sua senha", "Use este link para escolher uma senha nova:\n" + link
				+ "\n\nO link vale por 1 hora e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta "
				+ "mensagem: a sua senha continua a mesma.");
	}

	/** "quinta-feira, 7 de março, às 10:00" no fuso da empresa. */
	public static String formatWhen(java.time.Instant when, java.time.ZoneId zone) {
		java.time.ZonedDateTime local = when.atZone(zone);
		java.util.Locale pt = java.util.Locale.of("pt", "BR");
		return java.time.format.DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", pt).format(local) + ", às "
				+ java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(local);
	}

	/** Texto neutro de propósito: sem o nome do profissional nem motivo, porque a caixa de entrada pode ser vista por outros. */
	public static MailMessage requestReceived(String to, String whenText) {
		return new MailMessage(to, "Recebemos o seu pedido de horário", "Recebemos o seu pedido para " + whenText + ".\n\n"
				+ "O horário fica reservado até a resposta. Você receberá outro e-mail quando o pedido for respondido. "
				+ "Se não houver resposta em 48 horas, o pedido expira e o horário volta a ficar livre.");
	}

	/** Aviso ao profissional de que há um pedido esperando resposta. */
	public static MailMessage newRequest(String to, String whenText, String panelUrl) {
		return new MailMessage(to, "Novo pedido de horário", "Há um novo pedido de horário para " + whenText + ".\n\n"
				+ "Aprove ou recuse em: " + panelUrl + "\n\nSem resposta em 48 horas, o pedido expira.");
	}

	public static MailMessage patientAccess(String to, String link) {
		return new MailMessage(to, "Seu link de acesso", "Use este link para ver as suas próximas sessões:\n" + link + "\n\n"
				+ "O link vale por 15 minutos e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta mensagem.");
	}

	private static String modalityText(boolean online) {
		return online ? "online" : "presencial";
	}

	private static String linkText(boolean online, String meetUrl) {
		return online && meetUrl != null ? "\n\nLink da sessão online: " + meetUrl : "";
	}

	/** Sem o nome de quem atende nem o motivo: a caixa de entrada do paciente pode ser vista por outras pessoas. */
	public static MailMessage sessionRescheduled(String to, String whenText, boolean online, String meetUrl) {
		return new MailMessage(to, "Sua sessão foi remarcada", "Sua sessão foi remarcada para " + whenText + " ("
				+ modalityText(online) + ")." + linkText(online, meetUrl));
	}

	/** O motivo do cancelamento nunca vai no e-mail. */
	public static MailMessage sessionCancelled(String to, String whenText) {
		return new MailMessage(to, "Sua sessão foi cancelada", "A sessão de " + whenText + " não acontecerá. "
				+ "Para marcar outro horário, fale com o seu profissional.");
	}

	public static MailMessage requestApproved(String to, String whenText, boolean online, String meetUrl) {
		return new MailMessage(to, "Seu horário foi confirmado", "Seu horário está confirmado para " + whenText + " ("
				+ modalityText(online) + ")." + linkText(online, meetUrl));
	}

	public static MailMessage requestDeclined(String to, String whenText) {
		return new MailMessage(to, "Sobre o seu pedido de horário", "Não foi possível confirmar o horário pedido para "
				+ whenText + ". Você pode escolher outro horário no mesmo endereço em que fez o pedido.");
	}
}

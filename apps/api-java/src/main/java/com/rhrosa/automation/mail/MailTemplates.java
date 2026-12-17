package com.rhrosa.automation.mail;

/** Textos dos e-mails de conta. Sem senha, sem dado de saúde: a caixa de entrada pode ser vista por outras pessoas. */
public final class MailTemplates {

	private MailTemplates() {
	}

	private static MailMessage mail(String to, String subject, EmailContent content) {
		return new MailMessage(to, subject, content.toText(), EmailLayout.render(content), null);
	}

	public static MailMessage emailVerification(String to, String name, String link) {
		return mail(to, "Confirme seu e-mail", EmailContent.of("Confirme seu e-mail", "Olá, " + name + "!",
				"Para concluir o seu cadastro na Visão Psi, confirme que este e-mail é seu.")
				.withCta("Confirmar e-mail", link)
				.withNote("O link vale por 24 horas. Se não foi você, ignore esta mensagem."));
	}

	/** Convite criado pelo console: a pessoa define a senha pelo link. `name` pode ser nulo (convite só com o e-mail). */
	public static MailMessage invitation(String to, String name, String tenantName, String link) {
		String greeting = name == null || name.isBlank() ? "Olá!" : "Olá, " + name + "!";
		return mail(to, "Você foi convidado(a) para a Visão Psi", EmailContent.of("Você foi convidado(a)", greeting,
				"A conta de " + tenantName + " na Visão Psi está pronta. Escolha a sua senha para começar.")
				.withCta("Aceitar o convite", link)
				.withNote("O link vale por 7 dias e só pode ser usado uma vez. Se você não esperava este convite, ignore "
						+ "esta mensagem."));
	}

	/** Depois de confirmar o e-mail. Sem senha, sem link de acesso: só o endereço do painel. */
	public static MailMessage welcome(String to, String name, String panelLink) {
		return mail(to, "Bem-vindo(a) à Visão Psi", EmailContent.of("Sua conta está ativa", "Olá, " + name + "!",
				"Sua conta na Visão Psi está ativa. Acesse o painel quando quiser.").withCta("Abrir o painel", panelLink)
				.withNote("Se precisar de ajuda, é só responder esta mensagem."));
	}

	public static MailMessage passwordReset(String to, String link) {
		return mail(to, "Redefinir a sua senha", EmailContent.of("Redefinir a sua senha",
				"Recebemos um pedido para escolher uma senha nova na sua conta.")
				.withCta("Escolher nova senha", link)
				.withNote("O link vale por 1 hora e só pode ser usado uma vez. Se não foi você quem pediu, ignore esta "
						+ "mensagem: a sua senha continua a mesma."));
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
		return mail(to, "Recebemos o seu pedido de horário", EmailContent.of("Recebemos o seu pedido",
				"Recebemos o seu pedido para " + whenText + ".",
				"O horário fica reservado até a resposta. Você receberá outro e-mail quando o pedido for respondido.")
				.withNote("Se não houver resposta em 48 horas, o pedido expira e o horário volta a ficar livre."));
	}

	/** Aviso ao profissional de que há um pedido esperando resposta. */
	public static MailMessage newRequest(String to, String whenText, String panelUrl) {
		return mail(to, "Novo pedido de horário", EmailContent.of("Novo pedido de horário",
				"Há um novo pedido de horário para " + whenText + ".").withCta("Aprovar ou recusar", panelUrl)
				.withNote("Sem resposta em 48 horas, o pedido expira."));
	}

	public static MailMessage patientAccess(String to, String link) {
		return mail(to, "Seu link de acesso", EmailContent.of("Seu link de acesso",
				"Use o botão abaixo para ver as suas próximas sessões.").withCta("Ver minhas sessões", link)
				.withNote("O link vale por 15 minutos e só pode ser usado uma vez. Se não foi você quem pediu, ignore "
						+ "esta mensagem."));
	}

	private static String modalityText(boolean online) {
		return online ? "online" : "presencial";
	}

	/** O link da sessão online só entra quando a sessão é online e o profissional informou um. */
	private static EmailContent withSessionLink(EmailContent content, boolean online, String meetUrl) {
		return online && meetUrl != null ? content.withCta("Link da sessão online", meetUrl) : content;
	}

	/** Sem o nome de quem atende nem o motivo: a caixa de entrada do paciente pode ser vista por outras pessoas. */
	public static MailMessage sessionRescheduled(String to, String whenText, boolean online, String meetUrl) {
		return mail(to, "Sua sessão foi remarcada", withSessionLink(EmailContent.of("Sua sessão foi remarcada",
				"Sua sessão foi remarcada para " + whenText + " (" + modalityText(online) + ")."), online, meetUrl));
	}

	/** O motivo do cancelamento nunca vai no e-mail. */
	public static MailMessage sessionCancelled(String to, String whenText) {
		return mail(to, "Sua sessão foi cancelada", EmailContent.of("Sua sessão foi cancelada",
				"A sessão de " + whenText + " não acontecerá.",
				"Para marcar outro horário, fale com o seu profissional."));
	}

	public static MailMessage requestApproved(String to, String whenText, boolean online, String meetUrl) {
		return mail(to, "Seu horário foi confirmado", withSessionLink(EmailContent.of("Seu horário foi confirmado",
				"Seu horário está confirmado para " + whenText + " (" + modalityText(online) + ")."), online, meetUrl));
	}

	public static MailMessage requestDeclined(String to, String whenText) {
		return mail(to, "Sobre o seu pedido de horário", EmailContent.of("Sobre o seu pedido de horário",
				"Não foi possível confirmar o horário pedido para " + whenText + ".",
				"Você pode escolher outro horário no mesmo endereço em que fez o pedido."));
	}
}

package com.rhrosa.automation.mail;

import org.springframework.web.util.HtmlUtils;

/**
 * Moldura HTML dos e-mails: tabelas e estilos em linha, que é o que os leitores de e-mail aceitam. Todo texto e todo
 * endereço passam por escape; um endereço que não seja http(s) nunca vira link.
 */
final class EmailLayout {

	private static final String BRAND = "Visão Psi";
	private static final String GREEN = "#2f7360";
	private static final String INK = "#1c1917";
	private static final String BODY = "#44403c";
	private static final String MUTED = "#78716c";

	private EmailLayout() {
	}

	static String render(EmailContent content) {
		StringBuilder rows = new StringBuilder();
		for (String paragraph : content.paragraphs()) {
			rows.append("<p style=\"margin:0 0 16px;font-size:16px;line-height:1.6;color:").append(BODY).append("\">")
					.append(esc(paragraph)).append("</p>");
		}
		if (content.cta() != null) {
			rows.append(button(content.cta()));
		}
		if (content.note() != null) {
			rows.append("<p style=\"margin:24px 0 0;font-size:13px;line-height:1.5;color:").append(MUTED).append("\">")
					.append(esc(content.note())).append("</p>");
		}
		String preheader = content.paragraphs().isEmpty() ? content.heading() : content.paragraphs().get(0);
		return """
				<!DOCTYPE html>
				<html lang="pt-BR">
				<head>
				<meta charset="utf-8">
				<meta name="viewport" content="width=device-width,initial-scale=1">
				<title>%s</title>
				</head>
				<body style="margin:0;padding:0;background:#f5f5f4;font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif">
				<div style="display:none;max-height:0;overflow:hidden;opacity:0">%s</div>
				<table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f5f5f4">
				<tr><td align="center" style="padding:32px 16px">
				<table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:560px">
				<tr><td style="padding:0 4px 20px">
				<table role="presentation" cellpadding="0" cellspacing="0"><tr>
				<td style="width:32px;height:32px;background:%s;border-radius:8px;color:#ffffff;font-size:16px;font-weight:700;text-align:center;line-height:32px">V</td>
				<td style="padding-left:10px;font-size:18px;font-weight:600;color:%s">%s</td>
				</tr></table>
				</td></tr>
				<tr><td style="background:#ffffff;border-radius:12px;border:1px solid #e7e5e4;padding:32px 28px">
				<h1 style="margin:0 0 20px;font-size:22px;line-height:1.3;font-weight:600;color:%s">%s</h1>
				%s
				</td></tr>
				<tr><td style="padding:20px 4px 0;font-size:12px;line-height:1.5;color:%s;text-align:center">
				%s · Agenda para psicólogos<br>Você recebeu esta mensagem por causa de uma ação feita com o seu e-mail.
				</td></tr>
				</table>
				</td></tr>
				</table>
				</body>
				</html>
				""".formatted(esc(content.heading()), esc(preheader), GREEN, INK, BRAND, INK, esc(content.heading()), rows,
				MUTED, BRAND);
	}

	private static String button(EmailContent.Cta cta) {
		if (!isHttp(cta.url())) {
			return "<p style=\"margin:0 0 16px;font-size:16px;line-height:1.6;color:" + BODY + "\">" + esc(cta.label())
					+ ": " + esc(cta.url()) + "</p>";
		}
		String href = esc(cta.url());
		return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px 0 8px\"><tr>"
				+ "<td style=\"background:" + GREEN + ";border-radius:8px\"><a href=\"" + href
				+ "\" style=\"display:inline-block;padding:13px 24px;font-size:16px;font-weight:600;color:#ffffff;"
				+ "text-decoration:none\">" + esc(cta.label()) + "</a></td></tr></table>"
				+ "<p style=\"margin:12px 0 0;font-size:13px;line-height:1.5;color:" + MUTED
				+ "\">Se o botão não abrir, copie este endereço no navegador:<br><a href=\"" + href
				+ "\" style=\"color:" + GREEN + ";word-break:break-all\">" + href + "</a></p>";
	}

	private static boolean isHttp(String url) {
		return url != null && (url.startsWith("https://") || url.startsWith("http://"));
	}

	private static String esc(String value) {
		return HtmlUtils.htmlEscape(value);
	}
}

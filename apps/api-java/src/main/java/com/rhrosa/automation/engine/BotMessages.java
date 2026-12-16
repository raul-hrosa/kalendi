package com.rhrosa.automation.engine;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Textos do bot editáveis pela empresa. Aceitam {placeholders} do vocabulário. */
public record BotMessages(String welcome, String handoff, String handback, String invalid, String invalidOfferHuman,
		String expired, String unsupportedMedia, String error) {

	public static final BotMessages DEFAULT = new BotMessages(
			"Olá! Seja bem-vindo à {tenantName}. Como posso ajudar?",
			"Certo! Um atendente vai falar com você em breve.", "Voltei! Como posso ajudar?",
			"Não entendi. Escolha uma das opções abaixo:",
			"Ainda não consegui entender. Quer falar com um atendente?",
			"Faz um tempo que não conversamos. Vamos recomeçar?",
			"Ainda não consigo ouvir áudios nem ver arquivos. Pode escrever ou escolher uma opção?",
			"Tivemos um problema por aqui. Vou chamar um atendente para te ajudar.");

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)\\}");

	/** Troca {chave} pelos valores informados; chaves desconhecidas ficam como estão. */
	public static String fill(String text, Map<String, String> values) {
		Matcher m = PLACEHOLDER.matcher(text);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			String value = values.get(m.group(1));
			m.appendReplacement(out, Matcher.quoteReplacement(value != null ? value : m.group()));
		}
		m.appendTail(out);
		return out.toString();
	}
}

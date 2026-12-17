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

	private static final int MAX_LENGTH = 500;

	/** Os textos padrão como mapa, na ordem do contrato (gravados em tenant_settings.messages). */
	public static Map<String, String> defaultsAsMap() {
		Map<String, String> m = new java.util.LinkedHashMap<>();
		m.put("welcome", DEFAULT.welcome());
		m.put("handoff", DEFAULT.handoff());
		m.put("handback", DEFAULT.handback());
		m.put("invalid", DEFAULT.invalid());
		m.put("invalidOfferHuman", DEFAULT.invalidOfferHuman());
		m.put("expired", DEFAULT.expired());
		m.put("unsupportedMedia", DEFAULT.unsupportedMedia());
		m.put("error", DEFAULT.error());
		return m;
	}

	/**
	 * Textos da empresa sobre os padrões. Qualquer texto vazio ou longo demais invalida o conjunto inteiro, e vale o
	 * padrão (um texto estragado no banco não pode calar o bot).
	 */
	public static BotMessages fromStored(Map<String, String> stored) {
		Map<String, String> merged = new java.util.HashMap<>();
		merged.put("welcome", DEFAULT.welcome());
		merged.put("handoff", DEFAULT.handoff());
		merged.put("handback", DEFAULT.handback());
		merged.put("invalid", DEFAULT.invalid());
		merged.put("invalidOfferHuman", DEFAULT.invalidOfferHuman());
		merged.put("expired", DEFAULT.expired());
		merged.put("unsupportedMedia", DEFAULT.unsupportedMedia());
		merged.put("error", DEFAULT.error());
		if (stored != null) {
			stored.forEach((key, value) -> {
				if (merged.containsKey(key)) {
					merged.put(key, value);
				}
			});
		}
		for (String value : merged.values()) {
			if (value == null || value.isEmpty() || value.length() > MAX_LENGTH) {
				return DEFAULT;
			}
		}
		return new BotMessages(merged.get("welcome"), merged.get("handoff"), merged.get("handback"),
				merged.get("invalid"), merged.get("invalidOfferHuman"), merged.get("expired"),
				merged.get("unsupportedMedia"), merged.get("error"));
	}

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

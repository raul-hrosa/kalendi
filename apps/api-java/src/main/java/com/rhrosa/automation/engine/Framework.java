package com.rhrosa.automation.engine;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Interpretação da entrada e utilitários comuns aos estados. */
final class Framework {

	static final String OPTION_MENU = "core.menu";
	static final String OPTION_HUMAN = "core.human";
	static final String OPTION_CLOSE = "core.close";

	/** Opções aceitas mesmo fora da última mensagem: são sempre seguras. */
	private static final Set<String> GLOBAL_OPTIONS = Set.of(OPTION_MENU, OPTION_HUMAN, OPTION_CLOSE);
	private static final Pattern SMALL_NUMBER = Pattern.compile("^\\d{1,2}$");

	private Framework() {
	}

	/**
	 * Ordem da spec 5.4: ID de opção, número da última lista, depois texto. Clique em opção que não está na
	 * última mensagem é tratado como texto do título.
	 */
	static Resolved resolve(Inbound input, FlowContext ctx) {
		List<MenuOption> options = ctx.lastOptions == null ? List.of() : ctx.lastOptions;
		if (input instanceof Inbound.Option option) {
			if (GLOBAL_OPTIONS.contains(option.optionId()) || options.stream().anyMatch(o -> o.id().equals(option.optionId()))) {
				return Resolved.option(option.optionId());
			}
			return Resolved.text(Text.normalize(option.title()), option.title());
		}
		String raw = ((Inbound.Text) input).text();
		String text = Text.normalize(raw);
		if (SMALL_NUMBER.matcher(text).matches()) {
			int number = Integer.parseInt(text);
			if (number >= 1 && number <= options.size()) {
				return Resolved.option(options.get(number - 1).id());
			}
		}
		for (MenuOption o : options) {
			if (Text.normalize(o.title()).equals(text)) {
				return Resolved.option(o.id());
			}
		}
		return Resolved.text(text, raw.strip());
	}

	static List<MenuOption> optionsOf(Outbound content) {
		return switch (content) {
			case Outbound.Buttons b -> b.buttons().stream().map(x -> new MenuOption(x.id(), x.title())).toList();
			case Outbound.Choices c -> c.items().stream().map(x -> new MenuOption(x.id(), x.title())).toList();
			case Outbound.Plain p -> null;
		};
	}

	/** Junta um aviso ao conteúdo no mesmo balão (spec 5.9). */
	static Outbound withPrefix(Outbound content, String prefix) {
		if (prefix == null || prefix.isEmpty()) {
			return content;
		}
		String text = prefix + "\n\n" + content.text();
		return content.withText(text.length() <= 1024 ? text : content.text());
	}
}

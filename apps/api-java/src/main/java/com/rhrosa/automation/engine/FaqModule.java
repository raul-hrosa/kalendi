package com.rhrosa.automation.engine;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Módulo Perguntas frequentes (spec 5.8). */
public final class FaqModule {

	static final String TOPIC_LIST = "faq.TOPIC_LIST";
	static final String ANSWER = "faq.ANSWER";
	static final String FREE_TEXT = "faq.FREE_TEXT";
	static final String NO_MATCH = "faq.NO_MATCH";

	private static final String OPT_FREE = "faq.free";
	private static final String OPT_LIST = "faq.list";
	private static final Map<Weekday, String> DAY_PT = Map.of(Weekday.MON, "Seg", Weekday.TUE, "Ter", Weekday.WED,
			"Qua", Weekday.THU, "Qui", Weekday.FRI, "Sex", Weekday.SAT, "Sáb", Weekday.SUN, "Dom");

	private FaqModule() {
	}

	public static String servicesAnswer(List<ServiceInfo> services) {
		if (services.isEmpty()) {
			return "No momento não há opções disponíveis.";
		}
		NumberFormat money = NumberFormat.getCurrencyInstance(Locale.of("pt", "BR"));
		return services.stream().map(s -> {
			String price = s.price() != null
					? " — " + money.format(s.price()) : "";
			return "• " + s.name() + " (" + s.durationMinutes() + " min)" + price;
		}).collect(Collectors.joining("\n"));
	}

	/** "Seg a Sex: 08:00–12:00 e 13:00–18:00", agrupando dias seguidos iguais. */
	public static String hoursAnswer(BusinessHours hours) {
		Weekday[] days = Weekday.values();
		List<String> lines = new ArrayList<>();
		int i = 0;
		while (i < days.length) {
			String first = describe(hours, days[i]);
			int j = i;
			while (j + 1 < days.length && describe(hours, days[j + 1]).equals(first)) {
				j++;
			}
			String label = i == j ? DAY_PT.get(days[i]) : DAY_PT.get(days[i]) + " a " + DAY_PT.get(days[j]).toLowerCase(Locale.ROOT);
			lines.add(label + ": " + first);
			i = j + 1;
		}
		return String.join("\n", lines);
	}

	private static String describe(BusinessHours hours, Weekday day) {
		List<TimeRange> blocks = hours.blocks(day);
		return blocks.isEmpty() ? "fechado"
				: blocks.stream().map(r -> r.start() + "–" + r.end()).collect(Collectors.joining(" e "));
	}

	private static String answerText(Turn turn, FaqItem item) {
		return switch (item.source()) {
			case AUTO_SERVICES -> servicesAnswer(turn.deps.catalog().listServices());
			case AUTO_HOURS -> hoursAnswer(turn.tenant.businessHours());
			case MANUAL -> item.answer();
		};
	}

	/** Item com a palavra-chave mais longa encontrada no texto (mais específica vence). */
	static FaqItem match(List<FaqItem> items, String normalizedText) {
		FaqItem best = null;
		int bestScore = -1;
		for (FaqItem item : items) {
			List<String> keywords = new ArrayList<>(item.keywords());
			keywords.add(item.title());
			for (String keyword : keywords) {
				if (Text.containsKeyword(normalizedText, keyword)) {
					int score = Text.normalize(keyword).length();
					if (best == null || score > bestScore) {
						best = item;
						bestScore = score;
					}
				}
			}
		}
		return best;
	}

	static Goto answer(Turn turn, FaqItem item) {
		turn.actions.add(new FlowAction.Outcome(ModuleKey.FAQ, OutcomeType.FAQ_ANSWERED, item.id(), null));
		return Goto.to(ANSWER, Text.fit(answerText(turn, item), 900));
	}

	private static Goto freeText(Turn turn, String text, String raw) {
		FaqItem item = match(turn.deps.catalog().listFaq(), text);
		if (item != null) {
			return answer(turn, item);
		}
		turn.actions.add(new FlowAction.Outcome(ModuleKey.FAQ, OutcomeType.FAQ_UNANSWERED, null,
				Map.of("question", Text.fit(raw, 500))));
		return Goto.to(NO_MATCH);
	}

	static Map<String, StateDef> states() {
		return Map.of(TOPIC_LIST, new TopicList(), ANSWER, new AnswerState(), FREE_TEXT, new FreeTextState(),
				NO_MATCH, new NoMatchState());
	}

	static MenuOption menuEntry() {
		return new MenuOption("menu.faq", "Tirar dúvidas");
	}

	static boolean matchesMenuKeyword(String text) {
		return List.of("duvida", "duvidas", "pergunta", "informacao", "informacoes").stream()
				.anyMatch(k -> (" " + text + " ").contains(" " + k + " "));
	}

	/** Atalho do menu (spec 5.8): texto que bate com a FAQ responde direto. */
	static Goto shortcut(Turn turn, String text) {
		FaqItem item = match(turn.deps.catalog().listFaq(), text);
		return item == null ? null : answer(turn, item);
	}

	private abstract static class FaqState implements StateDef {
		@Override
		public ModuleKey module() {
			return ModuleKey.FAQ;
		}
	}

	private static final class TopicList extends FaqState {
		@Override
		public Rendered render(Turn turn) {
			List<FaqItem> items = turn.deps.catalog().listFaq().stream().limit(9).toList();
			if (items.isEmpty()) {
				return Rendered.redirect(Goto.to(FREE_TEXT));
			}
			List<Outbound.Item> list = new ArrayList<>(
					items.stream().map(i -> new Outbound.Item("faq:" + i.id(), Text.fit(i.title(), 24))).toList());
			list.add(new Outbound.Item(OPT_FREE, "Outra pergunta"));
			return Rendered.content(new Outbound.Choices("Sobre o que você quer saber?", "Ver dúvidas", list));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (OPT_FREE.equals(input.optionId())) {
				return Goto.to(FREE_TEXT);
			}
			List<FaqItem> items = turn.deps.catalog().listFaq();
			if (input.optionId() != null && input.optionId().startsWith("faq:")) {
				return items.stream().filter(i -> ("faq:" + i.id()).equals(input.optionId())).findFirst()
						.map(i -> answer(turn, i)).orElse(null);
			}
			if (input.text() != null) {
				FaqItem item = match(items, input.text());
				if (item != null) {
					return answer(turn, item);
				}
			}
			return null;
		}
	}

	private static final class AnswerState extends FaqState {
		@Override
		public Rendered render(Turn turn) {
			return Rendered.content(new Outbound.Buttons("Posso ajudar com mais alguma coisa?",
					List.of(new Outbound.Button(OPT_LIST, "Outras dúvidas"),
							new Outbound.Button(Framework.OPTION_MENU, "Menu"))));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (OPT_LIST.equals(input.optionId())) {
				return Goto.to(TOPIC_LIST);
			}
			// Uma nova pergunta digitada aqui é respondida direto.
			if (input.text() != null && input.raw() != null) {
				FaqItem item = match(turn.deps.catalog().listFaq(), input.text());
				if (item != null) {
					return answer(turn, item);
				}
			}
			return null;
		}
	}

	private static final class FreeTextState extends FaqState {
		@Override
		public Rendered render(Turn turn) {
			return Rendered.content(new Outbound.Plain("Escreva sua dúvida em poucas palavras."));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (input.text() == null || input.raw() == null) {
				return null;
			}
			return freeText(turn, input.text(), input.raw());
		}
	}

	private static final class NoMatchState extends FaqState {
		@Override
		public Rendered render(Turn turn) {
			return Rendered.content(new Outbound.Buttons("Não encontrei uma resposta para isso. Quer falar com um atendente?",
					List.of(new Outbound.Button(Framework.OPTION_HUMAN, "Falar com atendente"),
							new Outbound.Button(Framework.OPTION_MENU, "Menu"))));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (input.text() == null || input.raw() == null) {
				return null;
			}
			return freeText(turn, input.text(), input.raw());
		}
	}
}

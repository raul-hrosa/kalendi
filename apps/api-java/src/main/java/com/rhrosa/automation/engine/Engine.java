package com.rhrosa.automation.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Motor de fluxo (spec 5.1): um passo = estado + entrada → novo estado, respostas e ações. Não acessa banco nem
 * rede; tudo vem por {@link Ports.Deps}.
 */
public final class Engine {

	private static final String GOODBYE = "Atendimento encerrado. Quando precisar, é só mandar uma mensagem. 👋";
	private static final String UNAVAILABLE = "Essa opção não está mais disponível.";
	private static final int MAX_INVALID = 3;
	private static final int MAX_REDIRECTS = 5;

	private static final Set<String> MENU_WORDS = Set.of("menu", "inicio", "voltar", "comecar", "recomecar");
	private static final Set<String> CLOSE_WORDS = Set.of("sair", "encerrar", "tchau", "finalizar");
	private static final Set<String> HUMAN_WORDS = Set.of("atendente", "humano", "falar com atendente", "pessoa",
			"atendimento humano");

	private static final Map<String, StateDef> STATES = new HashMap<>();

	static {
		STATES.put(Steps.MAIN_MENU, new MainMenu());
		STATES.putAll(SchedulingModule.states());
		STATES.putAll(FaqModule.states());
	}

	private Engine() {
	}

	public static final String INITIAL_STATE = Steps.MAIN_MENU;

	/** Contexto de uma execução nova. {@code expired}: a anterior expirou por inatividade. */
	public static FlowContext initialContext(boolean expired) {
		return expired ? FlowContext.withIntro("expired") : FlowContext.empty();
	}

	public static Steps.Result step(Steps.Args args) {
		Turn turn = new Turn(args.tenant(), args.contact(), args.deps(), args.now(), args.context());
		String state = args.state();
		if (Steps.isTerminal(state)) {
			return new Steps.Result(state, turn.ctx, List.of(), List.of());
		}
		// Estado desconhecido ou de módulo desligado: volta ao menu com aviso (spec 5.0).
		StateDef def = STATES.get(state);
		if (def == null || unavailable(def, turn)) {
			turn.ctx = FlowContext.greeted();
			return arrive(turn, Goto.to(Steps.MAIN_MENU, UNAVAILABLE));
		}
		Resolved input = Framework.resolve(args.input(), turn.ctx);
		Goto goto_ = globalCommand(turn, state, input);
		if (goto_ == null) {
			goto_ = def.handle(turn, input);
		}
		if (goto_ == null) {
			return invalid(turn, state);
		}
		return arrive(turn, goto_);
	}

	/** Menu enviado quando o atendente devolve a conversa ao bot (spec 5.5). */
	public static Steps.Result handback(TenantInfo tenant, ContactInfo contact, Ports.Deps deps, java.time.Instant now) {
		Turn turn = new Turn(tenant, contact, deps, now, FlowContext.withIntro("handback"));
		return arrive(turn, Goto.to(Steps.MAIN_MENU));
	}

	private static boolean unavailable(StateDef def, Turn turn) {
		return def.module() != null && !turn.tenant.modules().contains(def.module());
	}

	private static Goto globalCommand(Turn turn, String state, Resolved input) {
		if (is(input, Framework.OPTION_HUMAN, HUMAN_WORDS)) {
			return Goto.to(Steps.HUMAN_HANDOFF);
		}
		if (is(input, Framework.OPTION_CLOSE, CLOSE_WORDS)) {
			return Goto.to(Steps.CLOSED);
		}
		if (is(input, Framework.OPTION_MENU, MENU_WORDS)) {
			if (SchedulingModule.COMPLETED.equals(state)) {
				turn.actions.add(new FlowAction.Restart());
			}
			turn.ctx = FlowContext.greeted();
			return Goto.to(Steps.MAIN_MENU);
		}
		return null;
	}

	private static boolean is(Resolved input, String optionId, Set<String> words) {
		return optionId.equals(input.optionId()) || (input.text() != null && words.contains(input.text()));
	}

	/** Desenha o estado de destino, seguindo redirecionamentos, e monta o resultado. */
	private static Steps.Result arrive(Turn turn, Goto target) {
		String to = target.to();
		String prefix = target.prefix();
		if (Steps.HUMAN_HANDOFF.equals(to)) {
			turn.actions.add(new FlowAction.Handoff());
			return finish(turn, to, List.of(new Outbound.Plain(turn.t(turn.tenant.messages().handoff()))));
		}
		if (Steps.CLOSED.equals(to)) {
			turn.actions.add(new FlowAction.Close());
			return finish(turn, to, List.of(new Outbound.Plain(GOODBYE)));
		}
		if (target.replies() != null) {
			return finish(turn, to, target.replies());
		}
		for (int i = 0; i < MAX_REDIRECTS; i++) {
			StateDef def = STATES.get(to);
			if (def == null || unavailable(def, turn)) {
				to = Steps.MAIN_MENU;
				prefix = UNAVAILABLE;
				continue;
			}
			Rendered rendered = def.render(turn);
			if (rendered.content() != null) {
				return finish(turn, to, List.of(Framework.withPrefix(rendered.content(), prefix)));
			}
			to = rendered.redirect().to();
			List<String> parts = new ArrayList<>();
			if (prefix != null && !prefix.isEmpty()) {
				parts.add(prefix);
			}
			if (rendered.redirect().prefix() != null && !rendered.redirect().prefix().isEmpty()) {
				parts.add(rendered.redirect().prefix());
			}
			prefix = parts.isEmpty() ? null : String.join("\n\n", parts);
		}
		throw new IllegalStateException("Redirecionamentos demais a partir de " + target.to());
	}

	private static Steps.Result finish(Turn turn, String state, List<Outbound> replies) {
		Outbound last = replies.isEmpty() ? null : replies.get(replies.size() - 1);
		List<MenuOption> options = last == null ? null : Framework.optionsOf(last);
		FlowContext context = turn.ctx.copy();
		context.invalidCount = 0;
		context.lastOptions = options;
		return new Steps.Result(state, context, replies, List.copyOf(turn.actions));
	}

	private static Steps.Result invalid(Turn turn, String state) {
		int count = (turn.ctx.invalidCount == null ? 0 : turn.ctx.invalidCount) + 1;
		if (count >= MAX_INVALID) {
			Steps.Result result = finish(turn, state, List.of(new Outbound.Buttons(
					turn.t(turn.tenant.messages().invalidOfferHuman()),
					List.of(new Outbound.Button(Framework.OPTION_HUMAN, "Falar com atendente"),
							new Outbound.Button(Framework.OPTION_MENU, "Menu")))));
			// Mantém as opções do estado (para "2" continuar valendo) e conta de novo a partir daqui.
			if (turn.ctx.lastOptions != null) {
				result.context().lastOptions = turn.ctx.lastOptions;
			}
			result.context().invalidCount = 0;
			return result;
		}
		Steps.Result result = arrive(turn, Goto.to(state, turn.t(turn.tenant.messages().invalid())));
		result.context().invalidCount = count;
		return result;
	}

	private static final class MainMenu implements StateDef {
		private static List<MenuOption> menuOptions(Turn turn) {
			List<MenuOption> options = new ArrayList<>();
			for (ModuleKey module : turn.tenant.modules()) {
				options.add(module == ModuleKey.SCHEDULING ? SchedulingModule.menuEntry(turn) : FaqModule.menuEntry());
			}
			options.add(new MenuOption(Framework.OPTION_HUMAN, "Falar com atendente"));
			return options;
		}

		@Override
		public Rendered render(Turn turn) {
			FlowContext ctx = turn.ctx;
			BotMessages messages = turn.tenant.messages();
			String text;
			if ("handback".equals(ctx.intro)) {
				text = turn.t(messages.handback());
			} else if (!Boolean.TRUE.equals(ctx.greeted)) {
				String welcome = turn.t(messages.welcome());
				text = "expired".equals(ctx.intro) ? turn.t(messages.expired()) + "\n\n" + welcome : welcome;
			} else {
				text = "Como posso ajudar?";
			}
			ctx.greeted = true;
			ctx.intro = null;

			List<MenuOption> options = menuOptions(turn);
			if (options.size() <= 3) {
				return Rendered.content(new Outbound.Buttons(text,
						options.stream().map(o -> new Outbound.Button(o.id(), o.title())).toList()));
			}
			return Rendered.content(new Outbound.Choices(text, "Ver opções", options.stream()
					.map(o -> new Outbound.Item(o.id(), Text.fit(o.title(), 24))).toList()));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			Set<ModuleKey> enabled = Set.copyOf(turn.tenant.modules());
			if (enabled.contains(ModuleKey.SCHEDULING)) {
				if ("menu.scheduling".equals(input.optionId())) {
					return Goto.to(SchedulingModule.SERVICE_SELECTION);
				}
				if (input.text() != null && SchedulingModule.matchesMenuKeyword(input.text(), turn)) {
					return Goto.to(SchedulingModule.SERVICE_SELECTION);
				}
			}
			if (enabled.contains(ModuleKey.FAQ)) {
				if ("menu.faq".equals(input.optionId())) {
					return Goto.to(FaqModule.TOPIC_LIST);
				}
				if (input.text() != null) {
					Goto direct = FaqModule.shortcut(turn, input.text());
					if (direct != null) {
						return direct;
					}
					if (FaqModule.matchesMenuKeyword(input.text())) {
						return Goto.to(FaqModule.TOPIC_LIST);
					}
				}
			}
			// Primeira mensagem ("oi", "bom dia"): mostra o menu sem chamar de resposta inválida.
			if (!Boolean.TRUE.equals(turn.ctx.greeted)) {
				return Goto.to(Steps.MAIN_MENU);
			}
			return null;
		}
	}
}

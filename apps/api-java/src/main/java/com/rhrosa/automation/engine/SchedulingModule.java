package com.rhrosa.automation.engine;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.rhrosa.automation.common.time.Iso;

/** Módulo Agendamento (spec 5.6). */
public final class SchedulingModule {

	public static final String SERVICE_SELECTION = "scheduling.SERVICE_SELECTION";
	public static final String DATE_SELECTION = "scheduling.DATE_SELECTION";
	public static final String TIME_SELECTION = "scheduling.TIME_SELECTION";
	public static final String CUSTOMER_NAME = "scheduling.CUSTOMER_NAME";
	public static final String CONFIRMATION = "scheduling.CONFIRMATION";
	public static final String COMPLETED = "scheduling.COMPLETED";

	private static final String OPT_MORE_TIMES = "scheduling.more_times";
	private static final String OPT_CONFIRM = "scheduling.confirm";
	private static final String OPT_CHANGE = "scheduling.change";
	private static final String OPT_CANCEL = "scheduling.cancel";
	private static final String OPT_DONE_MENU = "scheduling.done_menu";
	private static final String OPT_DONE_CLOSE = "scheduling.done_close";

	private static final int PAGE = 9;
	private static final Set<String> YES = Set.of("sim", "s", "confirmo", "confirmar", "ok", "pode", "isso");
	private static final Set<String> NO = Set.of("nao", "n", "cancelar", "cancela");
	private static final Pattern NAME = Pattern.compile("^\\p{L}[\\p{L}\\s.'-]{1,79}$");

	private SchedulingModule() {
	}

	static MenuOption menuEntry(Turn turn) {
		return new MenuOption("menu.scheduling", Text.fit(Text.capitalize(turn.t("agendar {appointment}")), 20));
	}

	static boolean matchesMenuKeyword(String text, Turn turn) {
		return List.of("agendar", "marcar", "agenda", Text.normalize(turn.tenant.vocabulary().appointment())).stream()
				.anyMatch(k -> (" " + text + " ").contains(" " + k + " "));
	}

	static Map<String, StateDef> states() {
		return Map.of(SERVICE_SELECTION, new ServiceSelection(), DATE_SELECTION, new DateSelection(), TIME_SELECTION,
				new TimeSelection(), CUSTOMER_NAME, new CustomerName(), CONFIRMATION, new Confirmation(), COMPLETED,
				new Completed());
	}

	private static ServiceInfo currentService(Turn turn) {
		if (turn.ctx.scheduling == null || turn.ctx.scheduling.serviceId == null) {
			return null;
		}
		String id = turn.ctx.scheduling.serviceId;
		return turn.deps.catalog().listServices().stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
	}

	private static Goto serviceGone(Turn turn) {
		turn.ctx.scheduling = new FlowContext.Scheduling();
		return Goto.to(SERVICE_SELECTION, turn.t("Essa {service} não está mais disponível."));
	}

	private abstract static class SchedulingState implements StateDef {
		@Override
		public ModuleKey module() {
			return ModuleKey.SCHEDULING;
		}
	}

	private static final class ServiceSelection extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			List<ServiceInfo> services = turn.deps.catalog().listServices().stream().limit(10).toList();
			if (services.isEmpty()) {
				return Rendered.redirect(Goto.to(Steps.MAIN_MENU,
						turn.t("No momento não há {services} disponíveis para agendamento.")));
			}
			return Rendered.content(new Outbound.Choices(turn.t("Qual {service} você deseja?"),
					Text.fit(turn.t("Ver {services}"), 20),
					services.stream().map(s -> new Outbound.Item("svc:" + s.id(), Text.fit(s.name(), 24),
							Text.fit(s.durationMinutes() + " min", 72))).toList()));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			List<ServiceInfo> services = turn.deps.catalog().listServices();
			ServiceInfo service = null;
			if (input.optionId() != null && input.optionId().startsWith("svc:")) {
				service = services.stream().filter(s -> ("svc:" + s.id()).equals(input.optionId())).findFirst()
						.orElse(null);
			} else if (input.text() != null) {
				String text = input.text();
				service = services.stream().filter(s -> Text.normalize(s.name()).equals(text)).findFirst()
						.orElseGet(() -> services.stream()
								.filter(s -> text.length() >= 4 && Text.normalize(s.name()).contains(text))
								.findFirst().orElse(null));
			}
			if (service == null) {
				return null;
			}
			turn.ctx.scheduling = new FlowContext.Scheduling();
			turn.ctx.scheduling.serviceId = service.id();
			return Goto.to(DATE_SELECTION);
		}
	}

	private static final class DateSelection extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			ServiceInfo service = currentService(turn);
			if (service == null) {
				return Rendered.redirect(serviceGone(turn));
			}
			List<LocalDate> days = turn.deps.availability().listDays(service, turn.now);
			if (days.isEmpty()) {
				return Rendered.redirect(Goto.to(SERVICE_SELECTION, turn.t(
						"Não há horários livres para " + service.name() + " nos próximos dias. Escolha outra {service}:")));
			}
			return Rendered.content(new Outbound.Choices("Dias com horários disponíveis para " + service.name() + ":",
					"Ver dias", days.stream().limit(10)
							.map(d -> new Outbound.Item("day:" + d, Zones.formatDayShort(d))).toList()));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (input.optionId() == null || !input.optionId().startsWith("day:")) {
				return null;
			}
			FlowContext.Scheduling s = turn.ctx.scheduling();
			s.date = input.optionId().substring(4);
			s.timePage = 0;
			s.startsAt = null;
			return Goto.to(TIME_SELECTION);
		}
	}

	private static final class TimeSelection extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			ServiceInfo service = currentService(turn);
			if (service == null) {
				return Rendered.redirect(serviceGone(turn));
			}
			FlowContext.Scheduling s = turn.ctx.scheduling();
			LocalDate date = LocalDate.parse(s.date);
			List<Instant> times = turn.deps.availability().listTimes(service, date, turn.now);
			if (times.isEmpty()) {
				return Rendered.redirect(
						Goto.to(DATE_SELECTION, "Os horários desse dia acabaram de ser preenchidos."));
			}
			int start = (s.timePage == null ? 0 : s.timePage) * PAGE;
			if (start >= times.size()) {
				start = 0;
				s.timePage = 0;
			}
			int remaining = times.size() - start;
			List<Instant> page = remaining > 10 ? times.subList(start, start + PAGE) : times.subList(start, times.size());
			List<Outbound.Item> items = new ArrayList<>(page.stream()
					.map(t -> new Outbound.Item("time:" + Iso.format(t), Zones.formatTime(t, turn.tenant.timezone())))
					.toList());
			if (remaining > 10) {
				items.add(new Outbound.Item(OPT_MORE_TIMES, "Ver mais horários"));
			}
			return Rendered.content(new Outbound.Choices(
					"Horários disponíveis em " + Zones.formatDayShort(date).toLowerCase() + ":", "Ver horários", items));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			FlowContext.Scheduling s = turn.ctx.scheduling();
			if (OPT_MORE_TIMES.equals(input.optionId())) {
				s.timePage = (s.timePage == null ? 0 : s.timePage) + 1;
				return Goto.to(TIME_SELECTION);
			}
			if (input.optionId() == null || !input.optionId().startsWith("time:")) {
				return null;
			}
			s.startsAt = input.optionId().substring(5);
			String known = turn.contact.name() == null ? "" : turn.contact.name().strip();
			if (!known.isEmpty()) {
				s.customerName = known;
				return Goto.to(CONFIRMATION);
			}
			return Goto.to(CUSTOMER_NAME);
		}
	}

	private static final class CustomerName extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			return Rendered.content(new Outbound.Plain(turn.t("Qual o nome do {customer}?")));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			String name = input.raw() == null ? null : input.raw().replaceAll("\\s+", " ").strip();
			if (input.optionId() != null || name == null || name.isEmpty() || !NAME.matcher(name).matches()) {
				return null;
			}
			turn.ctx.scheduling().customerName = name;
			turn.actions.add(new FlowAction.SetContactName(name));
			return Goto.to(CONFIRMATION);
		}
	}

	private static final class Confirmation extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			ServiceInfo service = currentService(turn);
			if (service == null) {
				return Rendered.redirect(serviceGone(turn));
			}
			FlowContext.Scheduling s = turn.ctx.scheduling();
			Instant startsAt = Instant.parse(s.startsAt);
			return Rendered.content(new Outbound.Buttons("Confirma o agendamento?\n*" + service.name() + "*, "
					+ Zones.formatDayLong(LocalDate.parse(s.date)) + " às "
					+ Zones.formatTime(startsAt, turn.tenant.timezone()) + ", em nome de " + s.customerName + ".",
					List.of(new Outbound.Button(OPT_CONFIRM, "Confirmar"),
							new Outbound.Button(OPT_CHANGE, "Trocar horário"),
							new Outbound.Button(OPT_CANCEL, "Cancelar"))));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			FlowContext.Scheduling s = turn.ctx.scheduling();
			boolean yes = OPT_CONFIRM.equals(input.optionId()) || (input.text() != null && YES.contains(input.text()));
			boolean no = OPT_CANCEL.equals(input.optionId()) || (input.text() != null && NO.contains(input.text()));
			if (OPT_CHANGE.equals(input.optionId())) {
				s.startsAt = null;
				return Goto.to(DATE_SELECTION);
			}
			if (no) {
				turn.ctx.scheduling = new FlowContext.Scheduling();
				return Goto.to(Steps.MAIN_MENU, turn.t("Tudo bem, a {appointment} não foi agendada."));
			}
			if (!yes) {
				return null;
			}
			ServiceInfo service = currentService(turn);
			if (service == null) {
				return serviceGone(turn);
			}
			Instant startsAt = Instant.parse(s.startsAt);
			Ports.BookingResult result = turn.deps.booking().book(new Ports.BookingRequest(service.id(), startsAt,
					startsAt.plus(Duration.ofMinutes(service.durationMinutes())), s.customerName));
			if (!result.ok()) {
				s.startsAt = null;
				s.timePage = 0;
				return Goto.to(TIME_SELECTION, "Esse horário acabou de ser preenchido. Escolha outro:");
			}
			turn.actions.add(new FlowAction.Outcome(ModuleKey.SCHEDULING, OutcomeType.APPOINTMENT_CREATED,
					result.appointmentId(), null));
			return Goto.to(COMPLETED);
		}
	}

	private static final class Completed extends SchedulingState {
		@Override
		public Rendered render(Turn turn) {
			FlowContext.Scheduling s = turn.ctx.scheduling();
			String when = Zones.formatDayShort(LocalDate.parse(s.date)).toLowerCase() + ", às "
					+ Zones.formatTime(Instant.parse(s.startsAt), turn.tenant.timezone());
			return Rendered.content(new Outbound.Buttons("Agendamento confirmado! ✅ Te esperamos " + when + ".",
					List.of(new Outbound.Button(OPT_DONE_MENU, "Menu"), new Outbound.Button(OPT_DONE_CLOSE, "Encerrar"))));
		}

		@Override
		public Goto handle(Turn turn, Resolved input) {
			if (OPT_DONE_MENU.equals(input.optionId())) {
				turn.actions.add(new FlowAction.Restart());
				turn.ctx = FlowContext.greeted();
				return Goto.to(Steps.MAIN_MENU);
			}
			if (OPT_DONE_CLOSE.equals(input.optionId())) {
				return Goto.to(Steps.CLOSED);
			}
			return null;
		}
	}
}

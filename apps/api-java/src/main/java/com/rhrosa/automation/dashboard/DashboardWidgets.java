package com.rhrosa.automation.dashboard;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.conversations.ConversationListItem;
import com.rhrosa.automation.conversations.ConversationStatus;
import com.rhrosa.automation.conversations.ConversationMode;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.engine.SchedulingModule;
import com.rhrosa.automation.engine.Vocabulary;
import com.rhrosa.automation.engine.Zones;

/**
 * Widgets do dashboard: o núcleo e um provedor por módulo (spec 7.8). Um módulo novo entra aqui com os seus widgets,
 * sem tela nova no front (kpi, funnel, list, timeseries).
 */
final class DashboardWidgets {

	static final String SCHEDULING_PREFIX = "scheduling.";
	private static final int LIST_SIZE = 10;
	private static final int TOP_FAQ = 5;
	private static final int SUBTITLE_MAX = 120;

	private static final Map<String, String> OUTCOME_LABELS = Map.of("appointment.created", "Agendamentos",
			"faq.answered", "Dúvidas respondidas", "faq.unanswered", "Dúvidas sem resposta");

	private DashboardWidgets() {
	}

	/** Os widgets de um módulo. */
	static List<Widget> of(ModuleKey module, DashboardMetrics m, DashboardScope s) {
		return switch (module) {
			case SCHEDULING -> scheduling(m, s);
			case FAQ -> faq(m, s);
		};
	}

	// ───────────── núcleo ─────────────

	static List<Widget> core(DashboardMetrics m, DashboardScope s, List<ConversationListItem> recent) {
		var outcomes = m.outcomes(s);
		List<Widget.Kpi.Part> parts = outcomes.byType().entrySet().stream().map(e -> new Widget.Kpi.Part(e.getKey(),
				OUTCOME_LABELS.getOrDefault(e.getKey(), e.getKey()), e.getValue())).toList();
		var recentList = Widget.ListOf.of("core.recent_conversations", "core", "Últimas conversas",
				"Nenhuma conversa ainda", recent.stream().map(DashboardWidgets::conversationItem).toList());
		return List.of(
				Widget.Kpi.of("core.conversations", "core", "Conversas", m.conversationsCreated(s)),
				Widget.Kpi.of("core.open", "core", "Conversas abertas", m.openConversations()).described("Agora"),
				Widget.Kpi.of("core.waiting_human", "core", "Aguardando humano", m.waitingHuman()).described("Agora"),
				Widget.Kpi.of("core.automation_rate", "core", "Taxa de automação", m.automationRate(s))
						.formatted("percent").described("Conversas encerradas sem passar por um atendente"),
				Widget.Kpi.of("core.with_outcome", "core", "Conversas com resultado", outcomes.total())
						.withBreakdown(parts),
				Widget.Timeseries.of("core.conversations_per_day", "core", "Conversas por dia",
						List.of(line(s, "conversations", "Conversas", m.conversationsPerDay(s)))),
				recentList);
	}

	private static Widget.Item conversationItem(ConversationListItem c) {
		String last = c.lastMessage() == null ? null : abbreviate(c.lastMessage().content());
		String badge = c.status() == ConversationStatus.CLOSED ? "Encerrada"
				: c.mode() == ConversationMode.HUMAN ? "Aguardando humano" : "Bot";
		String name = c.contact().name() != null ? c.contact().name() : c.contact().phone();
		return new Widget.Item(c.id().toString(), name, last, c.lastMessageAt(), badge, "/conversations/" + c.id());
	}

	private static String abbreviate(String text) {
		return text.length() <= SUBTITLE_MAX ? text : text.substring(0, SUBTITLE_MAX);
	}

	// ───────────── agendamento ─────────────

	static List<DashboardMetrics.Stage> schedulingFunnel(Vocabulary v) {
		return List.of(
				new DashboardMetrics.Stage("started", "Começaram a agendar",
						List.of(SchedulingModule.SERVICE_SELECTION)),
				new DashboardMetrics.Stage("service", "Escolheram " + v.service(),
						List.of(SchedulingModule.DATE_SELECTION)),
				new DashboardMetrics.Stage("day", "Escolheram o dia", List.of(SchedulingModule.TIME_SELECTION)),
				new DashboardMetrics.Stage("time", "Escolheram o horário",
						List.of(SchedulingModule.CUSTOMER_NAME, SchedulingModule.CONFIRMATION)),
				new DashboardMetrics.Stage("confirmation", "Chegaram à confirmação",
						List.of(SchedulingModule.CONFIRMATION)),
				new DashboardMetrics.Stage("completed", "Confirmaram", List.of(SchedulingModule.COMPLETED)));
	}

	static Map<String, String> schedulingStepLabels(Vocabulary v) {
		return Map.of(SchedulingModule.SERVICE_SELECTION, "Escolhendo " + v.service(),
				SchedulingModule.DATE_SELECTION, "Escolhendo o dia", SchedulingModule.TIME_SELECTION,
				"Escolhendo o horário", SchedulingModule.CUSTOMER_NAME, "Informando o nome",
				SchedulingModule.CONFIRMATION, "Confirmação", SchedulingModule.COMPLETED, "Concluído");
	}

	private static List<Widget> scheduling(DashboardMetrics m, DashboardScope s) {
		Vocabulary v = s.vocabulary();
		var funnel = m.funnel(s, schedulingFunnel(v), schedulingStepLabels(v), SCHEDULING_PREFIX);
		var next = m.upcomingAppointments(s.to(), LIST_SIZE).stream().map(a -> new Widget.Item(a.getId().toString(),
				a.getContact().getName() != null ? a.getContact().getName() : a.getContact().getPhone(),
				a.getService().getName() + " · " + Zones.formatDayShort(Zones.localDate(a.getScheduledAt(),
						s.timezone())) + " " + Zones.formatTime(a.getScheduledAt(), s.timezone()),
				Iso.format(a.getScheduledAt()), a.getSource() == AppointmentSource.BOT ? "Bot" : "Painel",
				"/appointments/" + a.getId())).toList();
		return List.of(
				Widget.Kpi.of("scheduling.bot_appointments", "scheduling", "Agendamentos pelo bot",
						m.botAppointments(s)),
				Widget.Kpi.of("scheduling.upcoming", "scheduling", "Agendamentos futuros", m.upcomingCount(s.to()))
						.described("Confirmados a partir de agora"),
				Widget.Kpi.of("scheduling.time_to_book", "scheduling", "Tempo até agendar",
						m.medianMinutesTo(s, SchedulingModule.COMPLETED)).formatted("minutes")
						.described("Mediana entre o início da conversa e a confirmação"),
				Widget.Funnel.of("scheduling.funnel", "scheduling", "Funil de agendamento",
						"Conversas que iniciaram o agendamento no período, por etapa alcançada", funnel),
				Widget.Timeseries.of("scheduling.appointments_per_day", "scheduling",
						"Agendamentos criados por dia",
						List.of(line(s, "bot", "Bot", m.appointmentsPerDay(s, AppointmentSource.BOT)),
								line(s, "admin", "Painel", m.appointmentsPerDay(s, AppointmentSource.ADMIN)))),
				Widget.ListOf.of("scheduling.upcoming_appointments", "scheduling", "Próximos agendamentos",
						"Nenhum agendamento futuro", next));
	}

	// ───────────── perguntas frequentes ─────────────

	private static List<Widget> faq(DashboardMetrics m, DashboardScope s) {
		var top = m.topFaq(s, TOP_FAQ).stream().map(t -> new Widget.Item(t.id().toString(), t.title(), null, null,
				t.count() == 1 ? "1 vez" : t.count() + " vezes", "/faq")).toList();
		return List.of(
				Widget.Kpi.of("faq.answered", "faq", "Dúvidas respondidas", m.outcomeCount(s, "faq.answered")),
				Widget.Kpi.of("faq.unanswered", "faq", "Dúvidas sem resposta", m.outcomeCount(s, "faq.unanswered"))
						.described("O bot não encontrou resposta e ofereceu um atendente"),
				Widget.ListOf.of("faq.top_questions", "faq", "Perguntas mais feitas",
						"Nenhuma pergunta respondida no período", top));
	}

	private static Widget.Line line(DashboardScope s, String key, String label, Map<LocalDate, Long> values) {
		List<Widget.Point> points = new ArrayList<>();
		for (LocalDate day : s.days()) {
			points.add(new Widget.Point(day.toString(), values.getOrDefault(day, 0L)));
		}
		return new Widget.Line(key, label, points);
	}
}

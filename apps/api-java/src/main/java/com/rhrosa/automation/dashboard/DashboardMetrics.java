package com.rhrosa.automation.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.appointments.Appointment;
import com.rhrosa.automation.appointments.AppointmentRepository;
import com.rhrosa.automation.appointments.AppointmentSource;
import com.rhrosa.automation.appointments.AppointmentStatus;
import com.rhrosa.automation.automation.AutomationEventRepository;
import com.rhrosa.automation.automation.AutomationExecutionRepository;
import com.rhrosa.automation.automation.ConversationOutcomeRepository;
import com.rhrosa.automation.automation.ExecutionStatus;
import com.rhrosa.automation.conversations.ConversationMode;
import com.rhrosa.automation.conversations.ConversationRepository;
import com.rhrosa.automation.conversations.ConversationStatus;
import com.rhrosa.automation.engine.Zones;
import com.rhrosa.automation.faq.FaqEntry;
import com.rhrosa.automation.faq.FaqRepository;

/**
 * Consultas do dashboard (spec 7.8). Tudo passa pelo filtro de empresa do Hibernate. As contagens por dia local são
 * feitas aqui, sobre os instantes do período: o fuso da empresa muda de uma para outra, e agrupar no banco exigiria
 * SQL nativo (sem o filtro de empresa).
 */
@Component
class DashboardMetrics {

	/** Etapa do funil: conta as execuções que chegaram a qualquer um dos {@code steps}. */
	record Stage(String key, String label, List<String> steps) {
	}

	private final ConversationRepository conversations;
	private final AppointmentRepository appointments;
	private final ConversationOutcomeRepository outcomes;
	private final AutomationEventRepository events;
	private final AutomationExecutionRepository executions;
	private final FaqRepository faq;

	DashboardMetrics(ConversationRepository conversations, AppointmentRepository appointments,
			ConversationOutcomeRepository outcomes, AutomationEventRepository events,
			AutomationExecutionRepository executions, FaqRepository faq) {
		this.conversations = conversations;
		this.appointments = appointments;
		this.outcomes = outcomes;
		this.events = events;
		this.executions = executions;
		this.faq = faq;
	}

	long conversationsCreated(DashboardScope s) {
		return conversations.countCreated(s.from(), s.to());
	}

	long openConversations() {
		return conversations.countByStatus(ConversationStatus.OPEN);
	}

	long waitingHuman() {
		return conversations.countByStatusAndMode(ConversationStatus.OPEN, ConversationMode.HUMAN);
	}

	/** Encerradas no período sem passar por humano ÷ encerradas no período; nulo sem encerradas. */
	Double automationRate(DashboardScope s) {
		long closed = conversations.countClosed(ConversationStatus.CLOSED, s.from(), s.to(), false);
		if (closed == 0) {
			return null;
		}
		return conversations.countClosed(ConversationStatus.CLOSED, s.from(), s.to(), true) / (double) closed;
	}

	/** Conversas com pelo menos um resultado no período, no total e por tipo (mais frequentes primeiro). */
	record Outcomes(long total, Map<String, Long> byType) {
	}

	Outcomes outcomes(DashboardScope s) {
		Map<String, Long> byType = new LinkedHashMap<>();
		outcomes.countByType(s.from(), s.to()).forEach(r -> byType.put(r.getType(), r.getTotal()));
		return new Outcomes(outcomes.countConversations(s.from(), s.to()), byType);
	}

	Map<LocalDate, Long> conversationsPerDay(DashboardScope s) {
		return perDay(conversations.createdBetween(s.from(), s.to()), s.timezone());
	}

	// ───────────── agendamento ─────────────

	long botAppointments(DashboardScope s) {
		return appointments.countBySourceAndCreatedAtBetween(AppointmentSource.BOT, s.from(), s.to());
	}

	long upcomingCount(Instant now) {
		return appointments.countByStatusAndScheduledAtAfter(AppointmentStatus.CONFIRMED, now);
	}

	List<Appointment> upcomingAppointments(Instant now, int limit) {
		return appointments.findFrom(AppointmentStatus.CONFIRMED, now, PageRequest.ofSize(limit));
	}

	/** Agendamentos criados por dia local, de uma origem. */
	Map<LocalDate, Long> appointmentsPerDay(DashboardScope s, AppointmentSource source) {
		List<Instant> instants = appointments.createdBetween(s.from(), s.to()).stream()
				.filter(a -> a.getSource() == source).map(AppointmentRepository.Created::getAt).toList();
		return perDay(instants, s.timezone());
	}

	/** Mediana, em minutos, entre o início da execução e a chegada a {@code step}; nulo sem dados. */
	Double medianMinutesTo(DashboardScope s, String step) {
		List<Double> minutes = events.arrivals(step, s.from(), s.to()).stream()
				.map(a -> (a.getArrivedAt().toEpochMilli() - a.getStartedAt().toEpochMilli()) / 60_000.0).sorted()
				.toList();
		if (minutes.isEmpty()) {
			return null;
		}
		// percentile_cont(0.5): no meio, ou a média dos dois do meio
		double position = 0.5 * (minutes.size() - 1);
		int low = (int) Math.floor(position);
		int high = (int) Math.ceil(position);
		double median = minutes.get(low) + (minutes.get(high) - minutes.get(low)) * (position - low);
		return Math.round(median * 10) / 10.0;
	}

	/**
	 * Funil (spec 7.8): execuções iniciadas no período que chegaram a cada etapa, e o abandono (expiradas ou
	 * canceladas) pela última etapa alcançada, entre as etapas do prefixo.
	 */
	DashboardViews.FunnelData funnel(DashboardScope s, List<Stage> stages, Map<String, String> stepLabels,
			String prefix) {
		Map<String, Set<UUID>> byStep = new HashMap<>();
		events.reachedSteps(prefix + "%", s.from(), s.to())
				.forEach(r -> byStep.computeIfAbsent(r.getStep(), k -> new HashSet<>()).add(r.getExecutionId()));

		List<DashboardViews.FunnelStep> steps = new ArrayList<>();
		long previous = -1;
		String biggest = null;
		long biggestLoss = 0;
		for (Stage stage : stages) {
			Set<UUID> ids = new HashSet<>();
			stage.steps().forEach(st -> ids.addAll(byStep.getOrDefault(st, Set.of())));
			long count = ids.size();
			long loss = previous < 0 ? 0 : Math.max(0, previous - count);
			Double conversion = previous > 0 ? count / (double) previous : null;
			if (loss > 0 && (biggest == null || loss > biggestLoss)) {
				biggest = stage.key();
				biggestLoss = loss;
			}
			previous = count;
			steps.add(new DashboardViews.FunnelStep(stage.key(), stage.label(), count, conversion, loss));
		}

		List<DashboardViews.Abandonment> abandonment = executions
				.abandonedBySteps(List.of(ExecutionStatus.EXPIRED, ExecutionStatus.CANCELLED), prefix + "%",
						s.from(), s.to())
				.stream().map(a -> new DashboardViews.Abandonment(a.getStep(),
						stepLabels.getOrDefault(a.getStep(), a.getStep()), a.getTotal()))
				.sorted(Comparator.comparingLong(DashboardViews.Abandonment::count).reversed()).toList();
		return new DashboardViews.FunnelData(steps, biggest, abandonment);
	}

	// ───────────── perguntas frequentes ─────────────

	long outcomeCount(DashboardScope s, String type) {
		return outcomes.countByTypeAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(type, s.from(), s.to());
	}

	record TopFaq(UUID id, String title, long count) {
	}

	/** Perguntas mais respondidas no período. */
	List<TopFaq> topFaq(DashboardScope s, int limit) {
		var groups = outcomes.topRefs("faq.answered", s.from(), s.to(), PageRequest.ofSize(limit));
		Collection<UUID> ids = groups.stream().map(ConversationOutcomeRepository.RefCount::getRefId).toList();
		Map<UUID, String> titles = faq.findAllById(ids).stream()
				.collect(Collectors.toMap(FaqEntry::getId, FaqEntry::getTitle));
		return groups.stream().filter(g -> titles.containsKey(g.getRefId()))
				.map(g -> new TopFaq(g.getRefId(), titles.get(g.getRefId()), g.getTotal())).toList();
	}

	private static Map<LocalDate, Long> perDay(Collection<Instant> instants, ZoneId zone) {
		return instants.stream().collect(Collectors.groupingBy(i -> Zones.localDate(i, zone), Collectors.counting()));
	}
}

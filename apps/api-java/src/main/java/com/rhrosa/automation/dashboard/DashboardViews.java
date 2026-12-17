package com.rhrosa.automation.dashboard;

import java.util.List;

import com.rhrosa.automation.appointments.AppointmentView;
import com.rhrosa.automation.conversations.ConversationListItem;

/** Respostas do dashboard (contratos dashboardOverviewSchema, dashboardFunnelSchema e listas). */
public final class DashboardViews {

	private DashboardViews() {
	}

	/** Indicadores da tabela de métricas (spec 7.8). Os de agendamento são nulos sem o módulo. */
	public record Overview(DashboardPeriod period, String from, String to, long conversations, long openConversations,
			long waitingHuman, Double automationRate, long conversationsWithOutcome, Long botAppointments,
			Long upcomingAppointments, Double medianMinutesToBook) {
	}

	public record Funnel(DashboardPeriod period, String from, String to, List<FunnelStep> steps,
			String biggestLossStep, List<Abandonment> abandonment, Double medianMinutesToBook) {
	}

	public record FunnelStep(String key, String label, long count, Double conversionFromPrevious,
			long lossFromPrevious) {
	}

	public record Abandonment(String step, String label, long count) {
	}

	/** Dados do funil sem o período (o que os widgets e a rota de funil compartilham). */
	public record FunnelData(List<FunnelStep> steps, String biggestLossStep, List<Abandonment> abandonment) {
	}

	public record RecentConversations(List<ConversationListItem> items) {
	}

	public record UpcomingAppointments(List<AppointmentView> items) {
	}

	public record Widgets(DashboardPeriod period, String from, String to, String timezone, List<Widget> widgets) {
	}
}

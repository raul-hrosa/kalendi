package com.rhrosa.automation.overview;

import java.util.List;

import com.rhrosa.automation.appointments.AppointmentView;

/** Indicadores do painel do psicólogo (contrato overviewSchema). Valores em centavos, a partir de {@code Service.price}. */
public record OverviewView(String timezone, Kpis kpis, List<Week> weekly, List<AppointmentView> today,
		List<AppointmentView> next, Pending pendingRequests, Finance finance) {

	public record Kpis(long sessionsToday, long sessionsThisWeek, long sessionsPrevWeek, Attendance attendance30d,
			Receivable receivable) {
	}

	/** Realizadas ÷ (realizadas + faltas) nos últimos 30 dias; 100 sem histórico. */
	public record Attendance(int percent, long noShows, long total) {
	}

	/** Sessões realizadas ainda não pagas. */
	public record Receivable(long cents, long count) {
	}

	/** Uma semana (começa na segunda-feira) do gráfico: 5 para trás, a atual e 2 à frente. */
	public record Week(String weekStart, long completed, long scheduled) {
	}

	public record Pending(long count, List<AppointmentView> items) {
	}

	public record Finance(String month, long receivedCents, long receivableCents, long forecastCents) {
	}
}

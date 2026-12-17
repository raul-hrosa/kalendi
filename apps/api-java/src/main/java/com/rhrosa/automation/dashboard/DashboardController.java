package com.rhrosa.automation.dashboard;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.FieldErrors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "dashboard")
@RestController
@RequestMapping("/api/v1/dashboard")
class DashboardController {

	private final DashboardService dashboard;

	DashboardController(DashboardService dashboard) {
		this.dashboard = dashboard;
	}

	@Operation(summary = "Widgets do núcleo e dos módulos ligados",
			description = "Lista ordenada de widgets kpi, funnel, list ou timeseries (spec 7.8).")
	@GetMapping("/widgets")
	DashboardViews.Widgets widgets(@RequestParam(required = false) String period) {
		return dashboard.widgets(period(period));
	}

	@Operation(summary = "Indicadores (tabela de métricas da spec 7.8)")
	@GetMapping("/overview")
	DashboardViews.Overview overview(@RequestParam(required = false) String period) {
		return dashboard.overview(period(period));
	}

	@Operation(summary = "Funil de agendamento por etapa",
			description = "Inclui a etapa de maior perda e o abandono pela última etapa alcançada.")
	@GetMapping("/funnel")
	DashboardViews.Funnel funnel(@RequestParam(required = false) String period) {
		return dashboard.funnel(period(period));
	}

	@Operation(summary = "Últimas 10 conversas")
	@GetMapping("/recent-conversations")
	DashboardViews.RecentConversations recentConversations() {
		return dashboard.recentConversations();
	}

	@Operation(summary = "Próximos 10 agendamentos confirmados")
	@GetMapping("/upcoming-appointments")
	DashboardViews.UpcomingAppointments upcomingAppointments() {
		return dashboard.upcomingAppointments();
	}

	/** {@code 7d}, {@code 30d} (padrão) ou {@code 90d}. */
	private static DashboardPeriod period(String text) {
		if (text == null) {
			return DashboardPeriod.DAYS_30;
		}
		DashboardPeriod period = DashboardPeriod.parse(text);
		if (period == null) {
			throw new FieldErrors().add("period", "Use 7d, 30d ou 90d").throwNow();
		}
		return period;
	}
}

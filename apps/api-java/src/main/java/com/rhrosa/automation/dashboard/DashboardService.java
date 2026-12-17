package com.rhrosa.automation.dashboard;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.appointments.AppointmentView;
import com.rhrosa.automation.automation.TenantLoader;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.conversations.ConversationsService;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.engine.SchedulingModule;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantModule;
import com.rhrosa.automation.tenant.TenantModuleRepository;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

/** Dashboard da empresa (spec 7.8). */
@Service
public class DashboardService {

	private static final int LIST_SIZE = 10;

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final TenantModuleRepository modules;
	private final DashboardMetrics metrics;
	private final ConversationsService conversations;

	DashboardService(TenantRepository tenants, TenantSettingsRepository settings, TenantModuleRepository modules,
			DashboardMetrics metrics, ConversationsService conversations) {
		this.tenants = tenants;
		this.settings = settings;
		this.modules = modules;
		this.metrics = metrics;
		this.conversations = conversations;
	}

	/** Núcleo primeiro, depois os widgets de cada módulo ligado, na ordem do menu. */
	@Transactional(readOnly = true)
	public DashboardViews.Widgets widgets(DashboardPeriod period) {
		DashboardScope scope = scope(period);
		List<Widget> all = new ArrayList<>(DashboardWidgets.core(metrics, scope, conversations.recent(LIST_SIZE)));
		enabledModules().forEach(module -> all.addAll(DashboardWidgets.of(module, metrics, scope)));
		return new DashboardViews.Widgets(period, scope.fromIso(), scope.toIso(), scope.timezone().getId(), all);
	}

	@Transactional(readOnly = true)
	public DashboardViews.Overview overview(DashboardPeriod period) {
		DashboardScope s = scope(period);
		boolean scheduling = enabledModules().contains(ModuleKey.SCHEDULING);
		return new DashboardViews.Overview(period, s.fromIso(), s.toIso(), metrics.conversationsCreated(s),
				metrics.openConversations(), metrics.waitingHuman(), metrics.automationRate(s),
				metrics.outcomes(s).total(), scheduling ? metrics.botAppointments(s) : null,
				scheduling ? metrics.upcomingCount(s.to()) : null,
				scheduling ? metrics.medianMinutesTo(s, SchedulingModule.COMPLETED) : null);
	}

	@Transactional(readOnly = true)
	public DashboardViews.Funnel funnel(DashboardPeriod period) {
		DashboardScope s = scope(period);
		var data = metrics.funnel(s, DashboardWidgets.schedulingFunnel(s.vocabulary()),
				DashboardWidgets.schedulingStepLabels(s.vocabulary()), DashboardWidgets.SCHEDULING_PREFIX);
		return new DashboardViews.Funnel(period, s.fromIso(), s.toIso(), data.steps(), data.biggestLossStep(),
				data.abandonment(), metrics.medianMinutesTo(s, SchedulingModule.COMPLETED));
	}

	public DashboardViews.RecentConversations recentConversations() {
		return new DashboardViews.RecentConversations(conversations.recent(LIST_SIZE));
	}

	@Transactional(readOnly = true)
	public DashboardViews.UpcomingAppointments upcomingAppointments() {
		return new DashboardViews.UpcomingAppointments(metrics.upcomingAppointments(Instant.now(), LIST_SIZE).stream()
				.map(AppointmentView::of).toList());
	}

	private DashboardScope scope(DashboardPeriod period) {
		UUID tenantId = TenantContext.required();
		Tenant tenant = tenants.findById(tenantId).orElseThrow();
		var s = settings.findById(tenantId).orElseThrow();
		return DashboardScope.of(java.time.ZoneId.of(tenant.getTimezone()), TenantLoader.vocabulary(tenant, s), period,
				Instant.now());
	}

	/** Módulos ligados, na ordem do menu; um módulo gravado que o motor não conhece é ignorado. */
	private List<ModuleKey> enabledModules() {
		List<ModuleKey> keys = new ArrayList<>();
		for (TenantModule m : modules.findEnabled(TenantContext.required())) {
			try {
				keys.add(ModuleKey.ofKey(m.getModuleKey()));
			}
			catch (IllegalArgumentException ignored) {
				// módulo desconhecido
			}
		}
		return keys;
	}
}

package com.rhrosa.automation.platform;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.usage.BillingCycle;
import com.rhrosa.automation.usage.PlanKind;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

import tools.jackson.databind.json.JsonMapper;

/** Plano contratado: tipo, mensalidade, taxa de adesão e ciclo. */
@Service
class PlatformPlanService {

	/** Valores iniciais sugeridos dos planos (spec 15); {@code CUSTOM} parte do Essencial. */
	private record Preset(int monthlyPriceCents, int setupFeeCents) {
	}

	private static final Preset ESSENTIAL = new Preset(1_990, 0);
	private static final Preset PROFESSIONAL = new Preset(4_990, 0);

	private final TenantRepository tenants;
	private final TenantPlanRepository plans;
	private final AuditService audit;

	PlatformPlanService(TenantRepository tenants, TenantPlanRepository plans, AuditService audit) {
		this.tenants = tenants;
		this.plans = plans;
		this.audit = audit;
	}

	/** Só o que veio muda; o que falta vem do plano atual e, sem plano, do modelo do tipo. */
	@Transactional
	Map<String, Object> update(UUID tenantId, PlatformInputs.PlanChange in, Actor actor) {
		if (!tenants.existsById(tenantId)) {
			throw IdPath.notFound("Empresa");
		}
		TenantPlan current = plans.findById(tenantId).orElse(null);
		Map<String, Object> before = current == null ? null : PlatformTenantsService.plan(current);
		PlanKind kind = in.plan() != null ? in.plan() : current != null ? current.getPlan() : PlanKind.ESSENTIAL;
		Preset preset = kind == PlanKind.PROFESSIONAL ? PROFESSIONAL : ESSENTIAL;
		int monthly = pick(in.monthlyPriceCents(), current == null ? null : current.getMonthlyPriceCents(), preset.monthlyPriceCents());
		int setup = pick(in.setupFeeCents(), current == null ? null : current.getSetupFeeCents(), preset.setupFeeCents());
		BillingCycle cycle = in.billingCycle() != null ? in.billingCycle()
				: current != null ? current.getBillingCycle() : BillingCycle.MONTHLY;
		LocalDate started = in.startedAt() != null ? in.startedAt() : current != null ? current.getStartedAt() : LocalDate.now();
		TenantPlan saved;
		if (current == null) {
			saved = plans.save(new TenantPlan(tenantId, kind, monthly, setup, 0, 0, cycle, started));
		}
		else {
			current.change(kind, monthly, setup, current.getIncludedMessages(), current.getOveragePriceCents(), cycle, started);
			saved = current;
		}
		Map<String, Object> after = PlatformTenantsService.plan(saved);
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("from", before);
		meta.put("to", after);
		audit.record(AuditEntry.of("tenant.plan_updated", actor.userId(), tenantId, actor.ip()).withMetadata(meta));
		return after;
	}

	private static int pick(Integer given, Integer current, int preset) {
		return given != null ? given : current != null ? current : preset;
	}
}

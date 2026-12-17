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
import com.rhrosa.automation.usage.UsageService;
import com.rhrosa.automation.usage.UsageView;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Plano contratado (spec 3.19) e consumo do mês com o valor a faturar. */
@Service
class PlatformPlanService {

	/** Valores iniciais sugeridos dos planos (spec 15); {@code CUSTOM} parte do Essencial. */
	private record Preset(int monthlyPriceCents, int setupFeeCents, int includedMessages) {
	}

	private static final Preset ESSENTIAL = new Preset(24_900, 80_000, 1_000);
	private static final Preset PROFESSIONAL = new Preset(44_900, 150_000, 3_000);
	private static final int DEFAULT_OVERAGE_PRICE_CENTS = 8;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final TenantRepository tenants;
	private final TenantPlanRepository plans;
	private final UsageService usage;
	private final PlatformQueries queries;
	private final AuditService audit;

	PlatformPlanService(TenantRepository tenants, TenantPlanRepository plans, UsageService usage,
			PlatformQueries queries, AuditService audit) {
		this.tenants = tenants;
		this.plans = plans;
		this.usage = usage;
		this.queries = queries;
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
		int included = pick(in.includedMessages(), current == null ? null : current.getIncludedMessages(), preset.includedMessages());
		int overage = pick(in.overagePriceCents(), current == null ? null : current.getOveragePriceCents(), DEFAULT_OVERAGE_PRICE_CENTS);
		BillingCycle cycle = in.billingCycle() != null ? in.billingCycle()
				: current != null ? current.getBillingCycle() : BillingCycle.MONTHLY;
		LocalDate started = in.startedAt() != null ? in.startedAt() : current != null ? current.getStartedAt() : LocalDate.now();
		TenantPlan saved;
		if (current == null) {
			saved = plans.save(new TenantPlan(tenantId, kind, monthly, setup, included, overage, cycle, started));
		}
		else {
			current.change(kind, monthly, setup, included, overage, cycle, started);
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

	/** Consumo medido (contadores do WhatsApp), balões enviados no mês e o valor a faturar (mensalidade + excedente). */
	Map<String, Object> usage(UUID tenantId, String period) {
		Tenant tenant = tenants.findById(tenantId).orElseThrow(() -> IdPath.notFound("Empresa"));
		UsageView view = TenantContext.runAs(tenantId, () -> usage.usage(period));
		YearMonth month = YearMonth.parse(view.period());
		ZoneId zone = ZoneId.of(tenant.getTimezone());
		Map<String, Integer> sent = queries.outboundBySender(tenantId, month.atDay(1).atStartOfDay(zone).toInstant(),
				month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
		int bot = sent.getOrDefault("BOT", 0);
		int human = sent.getOrDefault("HUMAN", 0);
		TenantPlan plan = plans.findById(tenantId).orElse(null);
		Map<String, Object> out = new LinkedHashMap<>(JSON.convertValue(view, new TypeReference<Map<String, Object>>() {
		}));
		out.put("outbound", Map.of("bot", bot, "human", human, "total", bot + human));
		out.put("planDetails", plan == null ? null : PlatformTenantsService.plan(plan));
		out.put("invoiceCents", (plan == null ? 0 : plan.getMonthlyPriceCents()) + view.overageCents());
		return out;
	}
}

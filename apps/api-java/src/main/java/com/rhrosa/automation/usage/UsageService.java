package com.rhrosa.automation.usage;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.tenant.TenantRepository;

/** Consumo de mensagens do mês e franquia do plano (spec 7.7). */
@Service
public class UsageService {

	private final UsageCounterRepository counters;
	private final TenantPlanRepository plans;
	private final TenantRepository tenants;

	UsageService(UsageCounterRepository counters, TenantPlanRepository plans, TenantRepository tenants) {
		this.counters = counters;
		this.plans = plans;
		this.tenants = tenants;
	}

	/** {@code period}: {@code YYYY-MM}; nulo é o mês atual no fuso da empresa. */
	@Transactional(readOnly = true)
	public UsageView usage(String period) {
		UUID tenantId = TenantContext.required();
		String month = period != null ? period : YearMonth.now(ZoneId.of(
				tenants.findById(tenantId).orElseThrow().getTimezone())).toString();
		List<UsageView.Category> byCategory = counters.totalsOf(month).stream().map(c -> new UsageView.Category(
				c.getCategory(), c.getDelivered(), c.getFree(), c.getCost())).toList();
		var totals = new UsageView.Totals(byCategory.stream().mapToLong(UsageView.Category::delivered).sum(),
				byCategory.stream().mapToLong(UsageView.Category::free).sum(),
				byCategory.stream().mapToLong(UsageView.Category::estimatedCostCents).sum());
		TenantPlan plan = plans.findById(tenantId).orElse(null);
		long overage = plan == null ? 0 : Math.max(0, totals.delivered() - plan.getIncludedMessages());
		return new UsageView(month, byCategory, totals,
				plan == null ? null : new UsageView.Plan(plan.getPlan(), plan.getIncludedMessages(),
						plan.getOveragePriceCents(), plan.getMonthlyPriceCents()),
				overage, plan == null ? 0 : overage * plan.getOveragePriceCents(),
				plan != null && plan.getIncludedMessages() > 0
						? Math.round(totals.delivered() / (double) plan.getIncludedMessages() * 1000) / 10.0 : null);
	}
}

package com.rhrosa.automation.platform;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.billing.Subscription;
import com.rhrosa.automation.billing.SubscriptionHistory;
import com.rhrosa.automation.billing.SubscriptionItems;
import com.rhrosa.automation.billing.SubscriptionRepository;
import com.rhrosa.automation.billing.SubscriptionStatus;
import com.rhrosa.automation.catalog.PlanRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.tenant.TenantRepository;

/** Cortesia: meses de acesso concedidos pelo console, sem passar pelo provedor de cobrança. */
@Service
class PlatformCourtesyService {

	private final TenantRepository tenants;
	private final SubscriptionRepository subscriptions;
	private final AuditService audit;
	private final SubscriptionItems items;
	private final PlanRepository plans;
	private final SubscriptionHistory history;

	PlatformCourtesyService(TenantRepository tenants, SubscriptionRepository subscriptions, AuditService audit,
			SubscriptionItems items, PlanRepository plans, SubscriptionHistory history) {
		this.items = items;
		this.plans = plans;
		this.history = history;
		this.tenants = tenants;
		this.subscriptions = subscriptions;
		this.audit = audit;
	}

	/**
	 * Trava a empresa antes de mexer na assinatura: duas concessões ao mesmo tempo viram fila, e uma empresa sem
	 * assinatura (criada pelo console) ganha a sua uma só vez.
	 */
	@Transactional
	Map<String, Object> grant(UUID tenantId, PlatformInputs.Courtesy in, Actor actor) {
		tenants.lockById(tenantId).orElseThrow(() -> IdPath.notFound("Empresa"));
		Subscription sub = subscriptions.findById(tenantId).orElseGet(() -> subscriptions.save(new Subscription(tenantId)));
		if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
			throw new AppException(ErrorCode.CONFLICT,
					"A assinatura paga está ativa e o provedor continuaria cobrando. Cancele a cobrança antes de dar cortesia.",
					HttpStatus.CONFLICT, null);
		}
		Instant previous = sub.getCourtesyUntil();
		Instant now = Instant.now();
		plans.findById(sub.getPlanKey()).ifPresent(plan -> items.ensureBasePlan(tenantId, plan, now));
		Instant until = sub.grantCourtesy(in.months(), now);
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("months", in.months());
		meta.put("reason", in.reason());
		meta.put("until", Iso.format(until));
		meta.put("previousUntil", previous == null ? null : Iso.format(previous));
		history.record(tenantId, "courtesy_granted", Map.of("months", in.months(), "until", Iso.format(until)));
		audit.record(AuditEntry.of("subscription.courtesy_granted", actor.userId(), tenantId, actor.ip()).withMetadata(meta));
		return PlatformTenantsService.subscription(sub, now);
	}
}

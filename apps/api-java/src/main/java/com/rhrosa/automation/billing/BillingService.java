package com.rhrosa.automation.billing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.catalog.Addon;
import com.rhrosa.automation.catalog.AddonRepository;
import com.rhrosa.automation.catalog.Feature;
import com.rhrosa.automation.catalog.Plan;
import com.rhrosa.automation.catalog.PlanRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.usage.BillingCycle;
import com.rhrosa.automation.usage.PlanKind;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

/** Assinatura do psicólogo: estado, checkout, troca de plano e complementos, e eventos do provedor de cobrança. */
@Service
public class BillingService {

	private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

	/** O que interessa de um evento do Asaas (o restante do corpo é ignorado). */
	public record Event(String event, String subscriptionId, String dueDate) {
	}

	private final SubscriptionRepository subscriptions;
	private final TenantPlanRepository tenantPlans;
	private final PlanRepository catalog;
	private final AddonRepository addons;
	private final SubscriptionItems items;
	private final SubscriptionHistory history;
	private final Entitlements entitlements;
	private final TenantRepository tenants;
	private final AuditService audit;
	private final BillingGateway gateway;
	private final BillingProperties props;
	private final TransactionTemplate transactions;

	BillingService(SubscriptionRepository subscriptions, TenantPlanRepository tenantPlans, PlanRepository catalog,
			AddonRepository addons, SubscriptionItems items, SubscriptionHistory history, Entitlements entitlements,
			TenantRepository tenants, AuditService audit, BillingGateway gateway, BillingProperties props,
			TransactionTemplate transactions) {
		this.subscriptions = subscriptions;
		this.tenantPlans = tenantPlans;
		this.catalog = catalog;
		this.addons = addons;
		this.items = items;
		this.history = history;
		this.entitlements = entitlements;
		this.tenants = tenants;
		this.audit = audit;
		this.gateway = gateway;
		this.props = props;
		this.transactions = transactions;
	}

	private static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MILLIS);
	}

	@Transactional(readOnly = true)
	public BillingView get(UUID tenantId) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		Instant now = now();
		int daysLeft = 0;
		if (sub.getStatus() == SubscriptionStatus.TRIAL) {
			long millis = sub.getTrialEndsAt().toEpochMilli() - now.toEpochMilli();
			daysLeft = (int) Math.max(0, Math.ceil(millis / (double) DAY_MILLIS));
		}
		List<SubscriptionItem> relevant = items.relevant(tenantId, now);
		List<BillingView.Item> view = new ArrayList<>();
		String activePlan = sub.getPlanKey();
		int total = 0;
		for (SubscriptionItem i : relevant) {
			view.add(new BillingView.Item(i.getKind(), i.getItemKey(), nameOf(i), i.getPriceCents(),
					Iso.format(i.getStartsAt()), i.getEndsAt() == null ? null : Iso.format(i.getEndsAt())));
			if (i.getKind() == ItemKind.PLAN && i.isActiveAt(now)) {
				activePlan = i.getItemKey();
			}
			if (i.isForward()) {
				total += i.getPriceCents();
			}
		}
		List<BillingView.Feature> features = entitlements.granted(tenantId, now).entrySet().stream()
				.map(e -> new BillingView.Feature(e.getKey(), e.getValue())).toList();
		return new BillingView(sub.getStatus(), activePlan, Iso.format(sub.getTrialEndsAt()), daysLeft,
				sub.getCurrentPeriodEnd() == null ? null : Iso.format(sub.getCurrentPeriodEnd()),
				sub.getCourtesyUntil() == null ? null : Iso.format(sub.getCourtesyUntil()), sub.readOnly(now), view, total,
				features);
	}

	private String nameOf(SubscriptionItem item) {
		if (item.getKind() == ItemKind.PLAN) {
			return catalog.findById(item.getItemKey()).map(Plan::getName).orElse(item.getItemKey());
		}
		return addons.findById(item.getItemKey()).map(Addon::getName).orElse(item.getItemKey());
	}

	/**
	 * Confere a escolha contra o catálogo: plano ativo, complementos ativos que o plano aceita, sem repetição. Cada erro
	 * aponta para o campo (e a posição) que o causou.
	 */
	private SubscriptionItems.Selection resolve(String planKey, List<String> addonKeys) {
		FieldErrors errors = new FieldErrors();
		Plan plan = catalog.findById(planKey == null ? "" : planKey).filter(Plan::isActive).orElse(null);
		if (plan == null) {
			errors.add("planKey", "Escolha um plano disponível");
		}
		List<Addon> chosen = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		List<String> keys = addonKeys == null ? List.of() : addonKeys;
		for (int i = 0; i < keys.size(); i++) {
			String key = keys.get(i);
			String path = "addonKeys[" + i + "]";
			Addon addon = addons.findById(key).filter(Addon::isActive).orElse(null);
			if (addon == null) {
				errors.add(path, "Complemento indisponível");
			}
			else if (!seen.add(key)) {
				errors.add(path, "Complemento repetido");
			}
			else if (plan != null && !plan.getAddonKeys().contains(key)) {
				errors.add(path, "Este plano não aceita esse complemento");
			}
			else {
				chosen.add(addon);
			}
		}
		errors.throwIfAny();
		return new SubscriptionItems.Selection(plan, chosen);
	}

	/**
	 * Abre a cobrança no provedor (fora de transação: é uma chamada externa) e só depois grava os ids, o plano e os
	 * complementos escolhidos. O valor cobrado é o do plano mais os complementos, nos preços de hoje.
	 */
	public String checkout(UUID tenantId, String name, String email, String planKey, List<String> addonKeys) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
			throw new AppException(ErrorCode.CONFLICT,
					"Sua assinatura já está ativa. Para trocar de plano ou de complementos, use a tela de assinatura.",
					HttpStatus.CONFLICT, null);
		}
		SubscriptionItems.Selection selection = resolve(planKey, addonKeys);
		BillingGateway.Created created = gateway.createSubscription(
				new BillingGateway.NewSubscription(name, email, selection.label(), selection.totalCents(), tenantId));
		// O provedor antigo, se havia, deixa de cobrar: o novo passa a valer.
		String previous = sub.getGatewaySubscriptionId();
		transactions.executeWithoutResult(status -> store(tenantId, selection, created));
		if (previous != null) {
			try {
				gateway.cancel(previous);
			}
			catch (RuntimeException ignored) {
				// já foi trocado no banco; a cobrança antiga fica para o suporte conferir
			}
		}
		return created.checkoutUrl();
	}

	private void store(UUID tenantId, SubscriptionItems.Selection selection, BillingGateway.Created created) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		Plan plan = selection.plan();
		sub.attachGateway(plan.getKey(), created.customerId(), created.subscriptionId());
		Instant now = now();
		// Antes do primeiro pagamento nada está agendado: qualquer escolha vale na hora.
		items.change(tenantId, selection, now, now);
		syncTenantPlan(tenantId, plan, selection.totalCents());
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("planKey", plan.getKey());
		data.put("addonKeys", selection.addons().stream().map(Addon::getKey).toList());
		data.put("monthlyTotalCents", selection.totalCents());
		history.record(tenantId, "plan_selected", data);
	}

	/**
	 * Troca de plano e de complementos de uma assinatura ativa. Upgrade e complemento novo valem na hora; downgrade e
	 * remoção, no fim do período pago. O valor das próximas cobranças é atualizado no provedor; se ele falhar, nada muda.
	 */
	@Transactional
	public BillingView change(UUID tenantId, UUID actorUserId, String ip, String planKey, List<String> addonKeys) {
		tenants.lockById(tenantId).orElseThrow(() -> IdPath.notFound("Empresa"));
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		if (sub.getStatus() != SubscriptionStatus.ACTIVE) {
			throw new AppException(ErrorCode.CONFLICT,
					sub.getStatus() == SubscriptionStatus.TRIAL
							? "Escolha o plano e os complementos ao assinar. A troca vale depois do primeiro pagamento."
							: "Regularize o pagamento antes de trocar de plano ou de complementos.",
					HttpStatus.CONFLICT, null);
		}
		SubscriptionItems.Selection selection = resolve(planKey, addonKeys);
		Instant now = now();
		Instant periodEnd = sub.getCurrentPeriodEnd() != null && sub.getCurrentPeriodEnd().isAfter(now)
				? sub.getCurrentPeriodEnd() : now;
		int before = items.forwardTotal(tenantId);
		SubscriptionItems.Change change = items.change(tenantId, selection, now, periodEnd);
		if (change.isEmpty()) {
			return get(tenantId);
		}
		int after = items.forwardTotal(tenantId);
		if (after != before && sub.getGatewaySubscriptionId() != null) {
			gateway.updateValue(sub.getGatewaySubscriptionId(), after);
		}
		sub.selectPlan(selection.plan().getKey());
		syncTenantPlan(tenantId, selection.plan(), after);
		record(tenantId, actorUserId, ip, change, before, after);
		return get(tenantId);
	}

	private void record(UUID tenantId, UUID actorUserId, String ip, SubscriptionItems.Change change, int before, int after) {
		if (change.planChanged()) {
			Map<String, Object> data = new LinkedHashMap<>();
			data.put("from", change.fromPlan());
			data.put("to", change.toPlan());
			data.put("upgrade", change.upgrade());
			data.put("effectiveAt", Iso.format(change.planEffectiveAt()));
			history.record(tenantId, "plan_changed", data);
		}
		for (String key : change.added()) {
			history.record(tenantId, "addon_added", Map.of("key", key));
		}
		for (String key : change.removed()) {
			history.record(tenantId, "addon_removed", Map.of("key", key));
		}
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("from", change.fromPlan());
		meta.put("to", change.toPlan());
		meta.put("added", change.added());
		meta.put("removed", change.removed());
		meta.put("monthlyTotalBeforeCents", before);
		meta.put("monthlyTotalAfterCents", after);
		audit.record(AuditEntry.of("subscription.changed", actorUserId, tenantId, ip).withMetadata(meta));
	}

	/** O console ainda mostra o "valor combinado" em tenant_plans; ele acompanha o total da assinatura. */
	private void syncTenantPlan(UUID tenantId, Plan plan, int totalCents) {
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		TenantPlan current = tenantPlans.findById(tenantId).orElse(null);
		PlanKind kind = legacyKind(plan.getKey());
		int included = plan.quotaOf(Feature.WHATSAPP_MESSAGES);
		if (current == null) {
			tenantPlans.save(new TenantPlan(tenantId, kind, totalCents, 0, included, TenantPlan.DEFAULT_OVERAGE_PRICE_CENTS,
					BillingCycle.MONTHLY, today));
		}
		else {
			current.change(kind, totalCents, 0, included, TenantPlan.DEFAULT_OVERAGE_PRICE_CENTS,
					current.getBillingCycle(), current.getStartedAt());
		}
	}

	/** O console ainda classifica o plano pelos dois tipos de antes; o resto do catálogo é "personalizado". */
	private static PlanKind legacyKind(String planKey) {
		return switch (planKey) {
			case "BASIC" -> PlanKind.ESSENTIAL;
			case "COMPLETE" -> PlanKind.PROFESSIONAL;
			default -> PlanKind.CUSTOM;
		};
	}

	/** Planos ativos que a psicóloga pode contratar, cada um com os complementos ativos que ele aceita. */
	@Transactional(readOnly = true)
	public List<AvailablePlan> availablePlans() {
		return catalog.findAllByActiveTrueOrderBySortOrderAscKeyAsc().stream().map(plan -> {
			List<AvailablePlan.AvailableAddon> offered = addons.findAllById(plan.getAddonKeys()).stream()
					.filter(Addon::isActive)
					.sorted(Comparator.comparingInt(Addon::getSortOrder).thenComparing(Addon::getKey))
					.map(a -> new AvailablePlan.AvailableAddon(a.getKey(), a.getName(), a.getDescription(),
							a.getMonthlyPriceCents()))
					.toList();
			return new AvailablePlan(plan.getKey(), plan.getName(), plan.getDescription(), plan.getMonthlyPriceCents(),
					offered);
		}).toList();
	}

	/** O token do webhook confere em tempo constante; sem token configurado, nada entra. */
	public boolean isValidWebhookToken(String received) {
		String expected = props.webhookToken();
		if (expected == null || received == null) {
			return false;
		}
		return MessageDigest.isEqual(received.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Aplica um evento do provedor. Cada evento trava a linha da assinatura, então repetir ou receber dois iguais ao
	 * mesmo tempo dá o mesmo resultado. Cancelada nunca volta.
	 */
	@Transactional
	public void applyEvent(Event e) {
		if (e.event() == null || e.subscriptionId() == null) {
			return;
		}
		Subscription sub = subscriptions.findByGatewaySubscriptionId(e.subscriptionId()).orElse(null);
		if (sub == null || sub.getStatus() == SubscriptionStatus.CANCELLED) {
			return;
		}
		switch (e.event()) {
			case "PAYMENT_CONFIRMED", "PAYMENT_RECEIVED" -> {
				Instant end = periodEnd(e.dueDate());
				if (sub.getStatus() != SubscriptionStatus.ACTIVE || !end.equals(sub.getCurrentPeriodEnd())) {
					history.record(sub.getTenantId(), "payment_confirmed", Map.of("periodEnd", Iso.format(end)));
				}
				sub.activate(end);
			}
			case "PAYMENT_OVERDUE" -> {
				if (sub.getStatus() != SubscriptionStatus.PAST_DUE) {
					history.record(sub.getTenantId(), "payment_overdue", Map.of());
				}
				sub.markPastDue();
			}
			case "SUBSCRIPTION_DELETED" -> {
				history.record(sub.getTenantId(), "cancelled", Map.of());
				sub.cancel();
			}
			default -> {
			}
		}
	}

	/** Um mês depois do vencimento da fatura paga (hoje, se o provedor não mandou a data). */
	private static Instant periodEnd(String dueDate) {
		Instant due = Instant.now();
		if (dueDate != null) {
			try {
				due = LocalDate.parse(dueDate).atStartOfDay(ZoneOffset.UTC).toInstant();
			}
			catch (DateTimeParseException ignored) {
				// data ilegível: conta a partir de agora em vez de recusar um pagamento já feito
			}
		}
		return due.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
	}
}

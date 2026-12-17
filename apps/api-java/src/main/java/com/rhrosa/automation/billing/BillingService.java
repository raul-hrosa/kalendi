package com.rhrosa.automation.billing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
import com.rhrosa.automation.usage.BillingCycle;
import com.rhrosa.automation.usage.PlanKind;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

/** Assinatura do psicólogo: estado, checkout e eventos do provedor de cobrança. */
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
	private final BillingGateway gateway;
	private final BillingProperties props;
	private final TransactionTemplate transactions;

	BillingService(SubscriptionRepository subscriptions, TenantPlanRepository tenantPlans, PlanRepository catalog,
			AddonRepository addons, BillingGateway gateway, BillingProperties props, TransactionTemplate transactions) {
		this.subscriptions = subscriptions;
		this.tenantPlans = tenantPlans;
		this.catalog = catalog;
		this.addons = addons;
		this.gateway = gateway;
		this.props = props;
		this.transactions = transactions;
	}

	@Transactional(readOnly = true)
	public BillingView get(UUID tenantId) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		Instant now = Instant.now();
		int daysLeft = 0;
		if (sub.getStatus() == SubscriptionStatus.TRIAL) {
			long millis = sub.getTrialEndsAt().toEpochMilli() - now.toEpochMilli();
			daysLeft = (int) Math.max(0, Math.ceil(millis / (double) DAY_MILLIS));
		}
		return new BillingView(sub.getStatus(), sub.getPlanKey(), Iso.format(sub.getTrialEndsAt()), daysLeft,
				sub.getCurrentPeriodEnd() == null ? null : Iso.format(sub.getCurrentPeriodEnd()),
				sub.getCourtesyUntil() == null ? null : Iso.format(sub.getCourtesyUntil()), sub.readOnly(now));
	}

	/** Abre a cobrança no provedor (fora de transação: é uma chamada externa) e só depois grava os ids e o plano. */
	public String checkout(UUID tenantId, String name, String email, String planKey) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		if (sub.getStatus() == SubscriptionStatus.ACTIVE) {
			throw new AppException(ErrorCode.CONFLICT,
					"Sua assinatura já está ativa. Para trocar de plano, fale com o suporte.", HttpStatus.CONFLICT, null);
		}
		// O preço e o nome vêm do catálogo agora: o provedor cobra o que o plano custa na hora da contratação.
		Plan plan = catalog.findById(planKey == null ? "" : planKey).filter(Plan::isActive)
				.orElseThrow(() -> new FieldErrors().add("planKey", "Escolha um plano disponível").throwNow());
		BillingGateway.Created created = gateway.createSubscription(
				new BillingGateway.NewSubscription(name, email, plan.getName(), plan.getMonthlyPriceCents(), tenantId));
		// O provedor antigo, se havia, deixa de cobrar: o novo passa a valer.
		String previous = sub.getGatewaySubscriptionId();
		transactions.executeWithoutResult(status -> store(tenantId, plan, created));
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

	private void store(UUID tenantId, Plan plan, BillingGateway.Created created) {
		Subscription sub = subscriptions.findById(tenantId).orElseThrow(() -> IdPath.notFound("Assinatura"));
		sub.attachGateway(plan.getKey(), created.customerId(), created.subscriptionId());
		LocalDate today = LocalDate.now(ZoneOffset.UTC);
		TenantPlan current = tenantPlans.findById(tenantId).orElse(null);
		PlanKind kind = legacyKind(plan.getKey());
		int included = plan.quotaOf(Feature.WHATSAPP_MESSAGES);
		if (current == null) {
			tenantPlans.save(new TenantPlan(tenantId, kind, plan.getMonthlyPriceCents(), 0, included,
					TenantPlan.DEFAULT_OVERAGE_PRICE_CENTS, BillingCycle.MONTHLY, today));
		}
		else {
			current.change(kind, plan.getMonthlyPriceCents(), 0, included, TenantPlan.DEFAULT_OVERAGE_PRICE_CENTS,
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
			case "PAYMENT_CONFIRMED", "PAYMENT_RECEIVED" -> sub.activate(periodEnd(e.dueDate()));
			case "PAYMENT_OVERDUE" -> sub.markPastDue();
			case "SUBSCRIPTION_DELETED" -> sub.cancel();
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

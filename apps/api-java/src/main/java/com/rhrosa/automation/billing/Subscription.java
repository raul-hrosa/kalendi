package com.rhrosa.automation.billing;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Assinatura do psicólogo (a chave é a própria empresa). Nasce no cadastro (teste grátis, via TenantProvisioner);
 * daqui em diante muda pelo checkout e pelos eventos do provedor de cobrança.
 */
@Entity
@Table(name = "subscriptions")
public class Subscription {

	@Id
	@Column(name = "tenant_id")
	private UUID tenantId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"SubscriptionStatus\"")
	private SubscriptionStatus status;

	/** Chave do plano no catálogo (tabela plans). */
	@Column(name = "plan_key", nullable = false)
	private String planKey;

	@Column(name = "trial_ends_at", nullable = false)
	private Instant trialEndsAt;

	@Column(name = "gateway_customer_id")
	private String gatewayCustomerId;

	@Column(name = "gateway_subscription_id")
	private String gatewaySubscriptionId;

	@Column(name = "current_period_end")
	private Instant currentPeriodEnd;

	@Column(name = "courtesy_until")
	private Instant courtesyUntil;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** Plano em que a empresa nasce (o do teste grátis). */
	public static final String DEFAULT_PLAN_KEY = "BASIC";

	protected Subscription() {
	}

	/** Empresa criada pelo console, que ainda não tinha assinatura: nasce com o teste já encerrado. */
	public Subscription(UUID tenantId) {
		this.tenantId = tenantId;
		this.status = SubscriptionStatus.TRIAL;
		this.planKey = DEFAULT_PLAN_KEY;
		this.trialEndsAt = Instant.now();
		this.updatedAt = this.trialEndsAt;
	}

	public UUID getTenantId() { return tenantId; }
	public SubscriptionStatus getStatus() { return status; }
	public String getPlanKey() { return planKey; }
	public Instant getTrialEndsAt() { return trialEndsAt; }
	public String getGatewaySubscriptionId() { return gatewaySubscriptionId; }
	public Instant getCurrentPeriodEnd() { return currentPeriodEnd; }
	public Instant getCourtesyUntil() { return courtesyUntil; }

	/**
	 * Concede {@code months} meses de acesso a partir do que vier por último: agora, o fim do teste em andamento ou o
	 * fim da cortesia anterior. Não vale para assinatura paga e ativa: o provedor continuaria cobrando.
	 */
	public Instant grantCourtesy(int months, Instant now) {
		Instant base = now;
		if (status == SubscriptionStatus.TRIAL && trialEndsAt.isAfter(base)) {
			base = trialEndsAt;
		}
		if (courtesyUntil != null && courtesyUntil.isAfter(base)) {
			base = courtesyUntil;
		}
		this.courtesyUntil = base.atZone(java.time.ZoneOffset.UTC).plusMonths(months).toInstant();
		touch();
		return courtesyUntil;
	}

	/** O checkout abriu uma cobrança nova: guarda os ids do provedor e o plano escolhido (o estado não muda). */
	public void attachGateway(String plan, String customerId, String subscriptionId) {
		this.planKey = plan;
		this.gatewayCustomerId = customerId;
		this.gatewaySubscriptionId = subscriptionId;
		touch();
	}

	/** Guarda o plano escolhido (o de daqui para a frente) numa troca de assinatura ativa. */
	public void selectPlan(String plan) {
		this.planKey = plan;
		touch();
	}

	/** Pagamento confirmado: ativa e estende o período pago. */
	public void activate(Instant periodEnd) {
		this.status = SubscriptionStatus.ACTIVE;
		this.currentPeriodEnd = periodEnd;
		touch();
	}

	public void markPastDue() {
		this.status = SubscriptionStatus.PAST_DUE;
		touch();
	}

	public void cancel() {
		this.status = SubscriptionStatus.CANCELLED;
		touch();
	}

	private void touch() {
		this.updatedAt = Instant.now();
	}

	/**
	 * Teste acabou, pagamento atrasado ou cancelada: o painel fica só para leitura e o link público sai do ar. Uma
	 * cortesia em vigor libera o acesso, qualquer que seja o estado.
	 */
	public boolean readOnly(Instant now) {
		if (courtesyUntil != null && courtesyUntil.isAfter(now)) {
			return false;
		}
		return switch (status) {
			case ACTIVE -> false;
			case TRIAL -> !trialEndsAt.isAfter(now);
			case PAST_DUE, CANCELLED -> true;
		};
	}
}

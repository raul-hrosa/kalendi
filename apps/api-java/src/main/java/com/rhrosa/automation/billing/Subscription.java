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

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "plan_key", nullable = false, columnDefinition = "\"SubscriptionPlanKey\"")
	private PlanKey planKey;

	@Column(name = "trial_ends_at", nullable = false)
	private Instant trialEndsAt;

	@Column(name = "gateway_customer_id")
	private String gatewayCustomerId;

	@Column(name = "gateway_subscription_id")
	private String gatewaySubscriptionId;

	@Column(name = "current_period_end")
	private Instant currentPeriodEnd;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Subscription() {
	}

	public UUID getTenantId() { return tenantId; }
	public SubscriptionStatus getStatus() { return status; }
	public PlanKey getPlanKey() { return planKey; }
	public Instant getTrialEndsAt() { return trialEndsAt; }
	public String getGatewaySubscriptionId() { return gatewaySubscriptionId; }
	public Instant getCurrentPeriodEnd() { return currentPeriodEnd; }

	/** O checkout abriu uma cobrança nova: guarda os ids do provedor e o plano escolhido (o estado não muda). */
	public void attachGateway(PlanKey plan, String customerId, String subscriptionId) {
		this.planKey = plan;
		this.gatewayCustomerId = customerId;
		this.gatewaySubscriptionId = subscriptionId;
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

	/** Teste acabou, pagamento atrasado ou cancelada: o painel fica só para leitura e o link público sai do ar. */
	public boolean readOnly(Instant now) {
		return switch (status) {
			case ACTIVE -> false;
			case TRIAL -> !trialEndsAt.isAfter(now);
			case PAST_DUE, CANCELLED -> true;
		};
	}
}

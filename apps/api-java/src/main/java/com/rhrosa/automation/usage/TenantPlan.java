package com.rhrosa.automation.usage;

import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Plano contratado pela empresa (franquia de mensagens e preços). A chave é a própria empresa. */
@Entity
@Table(name = "tenant_plans")
public class TenantPlan {

	/** Preço de cada mensagem acima da franquia, quando o plano não define outro. */
	public static final int DEFAULT_OVERAGE_PRICE_CENTS = 8;

	@Id
	@Column(name = "tenant_id")
	private UUID tenantId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"PlanKind\"")
	private PlanKind plan;

	@Column(name = "monthly_price_cents", nullable = false)
	private int monthlyPriceCents;

	@Column(name = "included_messages", nullable = false)
	private int includedMessages;

	@Column(name = "overage_price_cents", nullable = false)
	private int overagePriceCents;

	@Column(name = "setup_fee_cents", nullable = false)
	private int setupFeeCents;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "billing_cycle", nullable = false, columnDefinition = "\"BillingCycle\"")
	private BillingCycle billingCycle;

	@Column(name = "started_at", nullable = false)
	private java.time.LocalDate startedAt;

	protected TenantPlan() {
	}

	public TenantPlan(UUID tenantId, PlanKind plan, int monthlyPriceCents, int setupFeeCents, int includedMessages,
			int overagePriceCents, BillingCycle billingCycle, java.time.LocalDate startedAt) {
		this.tenantId = tenantId;
		this.plan = plan;
		this.monthlyPriceCents = monthlyPriceCents;
		this.setupFeeCents = setupFeeCents;
		this.includedMessages = includedMessages;
		this.overagePriceCents = overagePriceCents;
		this.billingCycle = billingCycle;
		this.startedAt = startedAt;
	}

	/** Troca todos os valores de uma vez (o console já resolveu o que ficou e o que mudou). */
	public void change(PlanKind plan, int monthlyPriceCents, int setupFeeCents, int includedMessages,
			int overagePriceCents, BillingCycle billingCycle, java.time.LocalDate startedAt) {
		this.plan = plan;
		this.monthlyPriceCents = monthlyPriceCents;
		this.setupFeeCents = setupFeeCents;
		this.includedMessages = includedMessages;
		this.overagePriceCents = overagePriceCents;
		this.billingCycle = billingCycle;
		this.startedAt = startedAt;
	}

	public UUID getTenantId() { return tenantId; }
	public PlanKind getPlan() { return plan; }
	public int getMonthlyPriceCents() { return monthlyPriceCents; }
	public int getIncludedMessages() { return includedMessages; }
	public int getOveragePriceCents() { return overagePriceCents; }
	public int getSetupFeeCents() { return setupFeeCents; }
	public BillingCycle getBillingCycle() { return billingCycle; }
	public java.time.LocalDate getStartedAt() { return startedAt; }
}

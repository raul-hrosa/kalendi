package com.rhrosa.automation.usage;

import java.util.UUID;

import org.hibernate.annotations.Immutable;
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
@Immutable
@Table(name = "tenant_plans")
public class TenantPlan {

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

	protected TenantPlan() {
	}

	public UUID getTenantId() { return tenantId; }
	public PlanKind getPlan() { return plan; }
	public int getMonthlyPriceCents() { return monthlyPriceCents; }
	public int getIncludedMessages() { return includedMessages; }
	public int getOveragePriceCents() { return overagePriceCents; }
}

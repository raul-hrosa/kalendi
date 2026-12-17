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
 * Assinatura do psicólogo (a chave é a própria empresa). Aqui só a leitura do estado; checkout e eventos do gateway
 * entram com a cobrança.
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

	@Column(name = "trial_ends_at", nullable = false)
	private Instant trialEndsAt;

	protected Subscription() {
	}

	public UUID getTenantId() { return tenantId; }
	public SubscriptionStatus getStatus() { return status; }
	public Instant getTrialEndsAt() { return trialEndsAt; }

	/** Teste acabou, pagamento atrasado ou cancelada: o painel fica só para leitura e o link público sai do ar. */
	public boolean readOnly(Instant now) {
		return switch (status) {
			case ACTIVE -> false;
			case TRIAL -> !trialEndsAt.isAfter(now);
			case PAST_DUE, CANCELLED -> true;
		};
	}
}

package com.rhrosa.automation.contacts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.common.persistence.AuditedEntity;
import com.rhrosa.automation.tenant.PaymentRule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Contato/paciente de uma empresa. O @TenantId do Hibernate filtra leituras e preenche a escrita. */
@Entity
@Table(name = "contacts")
public class Contact extends AuditedEntity {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	private String name;

	@Column(nullable = false)
	private String phone;

	private String email;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "payment_rule", columnDefinition = "\"PaymentRule\"")
	private PaymentRule paymentRule;

	@Column(name = "session_price")
	private BigDecimal sessionPrice;
	@Column(name = "erased_at")
	private Instant erasedAt;

	protected Contact() {
	}

	public Contact(String name, String phone) {
		this.name = name;
		this.phone = phone;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public String getName() { return name; }
	public String getPhone() { return phone; }
	public String getEmail() { return email; }
	public PaymentRule getPaymentRule() { return paymentRule; }
	public BigDecimal getSessionPrice() { return sessionPrice; }
	public Instant getErasedAt() { return erasedAt; }

	/** Anonimiza (LGPD): o cadastro continua, só sem identidade; o telefone vira um valor único e inútil. */
	public void erase(Instant at) {
		this.name = "Paciente removido";
		this.phone = "removido:" + id;
		this.email = null;
		this.paymentRule = null;
		this.sessionPrice = null;
		this.erasedAt = at;
	}

	public void setName(String name) { this.name = name; }
	public void setEmail(String email) { this.email = email; }
	public void setPaymentRule(PaymentRule paymentRule) { this.paymentRule = paymentRule; }
	public void setSessionPrice(BigDecimal sessionPrice) { this.sessionPrice = sessionPrice; }
}

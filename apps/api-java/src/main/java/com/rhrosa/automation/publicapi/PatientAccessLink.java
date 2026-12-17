package com.rhrosa.automation.publicapi;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Link de acesso do paciente, lido pelo token. A troca é pública e ainda não sabe a empresa, então esta visão da tabela
 * não leva {@code @TenantId} (o {@code tenant_id} é gravado e lido explicitamente). O apagamento de paciente usa a
 * outra visão, {@code PatientAccessToken}, que continua filtrada por empresa.
 */
@Entity
@Table(name = "patient_access_tokens")
public class PatientAccessLink {

	@Id
	@UuidGenerator
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false, updatable = false)
	private String email;

	@Column(name = "token_hash", nullable = false, updatable = false)
	private String tokenHash;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	protected PatientAccessLink() {
	}

	public PatientAccessLink(UUID tenantId, String email, String tokenHash, Instant expiresAt) {
		this.tenantId = tenantId;
		this.email = email;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public String getEmail() { return email; }
	public Instant getExpiresAt() { return expiresAt; }
	public Instant getUsedAt() { return usedAt; }
}

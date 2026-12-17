package com.rhrosa.automation.partners;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Pedido de parceria da landing. Tabela global (sem empresa): só o console da plataforma a lê. */
@Entity
@Table(name = "partner_applications")
public class PartnerApplication {

	@Id
	@UuidGenerator
	private UUID id;

	@Column(nullable = false, updatable = false)
	private String name;

	@Column(nullable = false, updatable = false)
	private String email;

	@Column(nullable = false, updatable = false)
	private String phone;

	@Column(nullable = false, updatable = false)
	private String crp;

	@Column(nullable = false, updatable = false)
	private String experience;

	@Column(nullable = false, updatable = false)
	private String format;

	@Column(updatable = false)
	private String challenge;

	@Column(nullable = false, updatable = false)
	private String source;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PartnerStatus status = PartnerStatus.NEW;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt = Instant.now();

	protected PartnerApplication() {
	}

	public PartnerApplication(String name, String email, String phone, String crp, String experience, String format,
			String challenge, String source) {
		this.name = name;
		this.email = email;
		this.phone = phone;
		this.crp = crp;
		this.experience = experience;
		this.format = format;
		this.challenge = challenge;
		this.source = source;
	}

	public void changeStatus(PartnerStatus next) {
		this.status = next;
		this.updatedAt = Instant.now();
	}

	public UUID getId() { return id; }
	public String getName() { return name; }
	public String getEmail() { return email; }
	public String getPhone() { return phone; }
	public String getCrp() { return crp; }
	public String getExperience() { return experience; }
	public String getFormat() { return format; }
	public String getChallenge() { return challenge; }
	public String getSource() { return source; }
	public PartnerStatus getStatus() { return status; }
	public Instant getCreatedAt() { return createdAt; }
	public Instant getUpdatedAt() { return updatedAt; }
}

package com.rhrosa.automation.auth;

import java.io.Serializable;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Chave composta de {@link Membership}. */
@Embeddable
public record MembershipId(@Column(name = "user_id") UUID userId, @Column(name = "tenant_id") UUID tenantId)
		implements Serializable {
}

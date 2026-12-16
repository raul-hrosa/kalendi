package com.rhrosa.automation.auth;

import java.util.UUID;

/** Claims do JWT do painel (aud {@code panel}). {@code iat} e {@code exp} em segundos. */
public record PanelClaims(UUID userId, UUID tenantId, long iat, long exp, Support support) {

	/** Sessão de suporte da RHROSA: operador e motivo. */
	public record Support(UUID by, String reason) {
	}
}

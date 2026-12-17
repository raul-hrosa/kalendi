package com.rhrosa.automation.platform;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SupportSessionRequest(
		@NotNull(message = "Descreva o motivo (mínimo 5 caracteres)") @Size(min = 5, max = 300,
				message = "Descreva o motivo (mínimo 5 caracteres, máximo 300)") String reason) {

	SupportSessionRequest {
		reason = reason == null ? null : reason.trim();
	}
}

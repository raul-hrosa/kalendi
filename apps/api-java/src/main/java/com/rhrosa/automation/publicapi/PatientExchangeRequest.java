package com.rhrosa.automation.publicapi;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PatientExchangeRequest(@NotNull(message = "Informe o token") @Size(min = 20, max = 100,
		message = "Token inválido") String token) {
}

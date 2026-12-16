package com.rhrosa.automation.services;

import java.math.BigDecimal;
import java.math.RoundingMode;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Nome até 24 caracteres e descrição até 72 (limites das listas do WhatsApp), duração de 5 a 480 minutos.
 * Textos são aparados; descrição vazia vira nula; o preço é arredondado a centavos.
 */
public record CreateServiceRequest(
		@NotBlank(message = "Informe o nome") @Size(max = 24, message = "Use no máximo 24 caracteres") String name,
		@Size(max = 72, message = "Use no máximo 72 caracteres") String description,
		@NotNull(message = "Informe a duração") @Min(5) @Max(480) Integer durationMinutes,
		@DecimalMin("0") @DecimalMax("99999999") BigDecimal price, Boolean active,
		@Min(0) @Max(10_000) Integer sortOrder) {

	public CreateServiceRequest {
		name = name == null ? null : name.trim();
		description = ServiceFields.blankToNull(description);
		price = price == null ? null : price.setScale(2, RoundingMode.HALF_UP);
		active = active == null ? Boolean.TRUE : active;
	}
}

package com.rhrosa.automation.services;

import java.math.BigDecimal;
import java.util.UUID;

import com.rhrosa.automation.common.time.Iso;

/** Serviço como o painel o recebe. {@code price} em reais (ex.: 250.5). */
public record ServiceView(UUID id, String name, String description, int durationMinutes, BigDecimal price,
		boolean active, int sortOrder, String createdAt, String updatedAt) {

	static ServiceView of(ServiceOffering s) {
		return new ServiceView(s.getId(), s.getName(), s.getDescription(), s.getDurationMinutes(), s.getPrice(),
				s.isActive(), s.getSortOrder(), Iso.format(s.getCreatedAt()), Iso.format(s.getUpdatedAt()));
	}
}

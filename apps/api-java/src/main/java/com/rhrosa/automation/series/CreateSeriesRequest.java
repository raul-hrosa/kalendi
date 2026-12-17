package com.rhrosa.automation.series;

import java.time.LocalDate;
import java.util.UUID;

import com.rhrosa.automation.appointments.AppointmentModality;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Série semanal: dia da semana (1 = segunda ... 7 = domingo), horário local e quantas sessões. Cada data vira uma
 * sessão independente. {@code startsOn}: primeiro dia considerado (padrão: hoje, no fuso da empresa).
 */
public record CreateSeriesRequest(@NotNull(message = "Informe o paciente") UUID contactId,
		@NotNull(message = "Informe o serviço") UUID serviceId,
		@NotNull(message = "Informe o dia da semana") @Min(value = 1, message = "Use de 1 (segunda) a 7 (domingo)") @Max(
				value = 7, message = "Use de 1 (segunda) a 7 (domingo)") Integer weekday,
		@NotNull(message = "Informe o horário") @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$",
				message = "Use o formato HH:MM") String startTime,
		AppointmentModality modality,
		@NotNull(message = "Informe quantas sessões") @Min(value = 1, message = "Use de 1 a 52") @Max(value = 52,
				message = "Use de 1 a 52") Integer count,
		LocalDate startsOn) {

	public CreateSeriesRequest {
		modality = modality == null ? AppointmentModality.IN_PERSON : modality;
	}
}

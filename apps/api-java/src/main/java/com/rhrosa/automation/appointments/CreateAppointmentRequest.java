package com.rhrosa.automation.appointments;

import java.time.Instant;
import java.util.UUID;

import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Criação manual (source ADMIN). Informe {@code contactId} (contato existente) ou {@code contact} (procura pelo
 * telefone e cria se não existir), só um dos dois; essa regra é conferida no serviço, que sabe o caminho do erro.
 */
public record CreateAppointmentRequest(@NotNull(message = "Informe o serviço") UUID serviceId,
		@NotNull(message = "Informe o horário") Instant startsAt, UUID contactId, @Valid NewContact contact,
		@Size(max = 1000, message = "Use no máximo 1000 caracteres") String notes, AppointmentModality modality) {

	public CreateAppointmentRequest {
		notes = Normalize.blankToNull(notes);
		modality = modality == null ? AppointmentModality.IN_PERSON : modality;
	}

	public record NewContact(@NotNull(message = "Informe o nome") @PersonName String name,
			@NotNull(message = "Informe o telefone") @Pattern(regexp = Normalize.PHONE_REGEX,
					message = Normalize.PHONE_MESSAGE) String phone) {

		public NewContact {
			name = Normalize.person(name);
			phone = Normalize.phone(phone);
		}
	}
}

package com.rhrosa.automation.publicapi;

import java.time.Instant;
import java.util.UUID;

import com.rhrosa.automation.appointments.AppointmentModality;
import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Pedido de sessão pelo link público. Sem motivo nem texto livre. {@code website} é o campo isca: pessoas não o veem;
 * robôs o preenchem.
 */
public record PublicBookingRequest(@NotNull(message = "Informe o serviço") UUID serviceId,
		@NotNull(message = "Informe o horário") Instant startsAt,
		@NotNull(message = "Informe a modalidade") AppointmentModality modality,
		@NotNull(message = "Informe seu nome") @PersonName(max = 120) String name,
		@NotNull(message = "Informe o telefone") @Pattern(regexp = Normalize.PHONE_REGEX,
				message = Normalize.PHONE_MESSAGE) String phone,
		@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
				message = Normalize.EMAIL_MESSAGE) String email,
		@Size(max = 200) String website) {

	public PublicBookingRequest {
		name = Normalize.person(name);
		phone = Normalize.phone(phone);
		email = Normalize.email(email);
	}
}

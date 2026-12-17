package com.rhrosa.automation.contacts;

import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;
import com.rhrosa.automation.tenant.PaymentRule;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Cadastro de paciente pelo painel. O telefone identifica o paciente na empresa. */
public record CreateContactRequest(@NotNull(message = "Informe o nome") @PersonName String name,
		@NotNull(message = "Informe o telefone") @Pattern(regexp = Normalize.PHONE_REGEX,
				message = Normalize.PHONE_MESSAGE) String phone,
		@Pattern(regexp = Normalize.EMAIL_REGEX, message = Normalize.EMAIL_MESSAGE) String email,
		PaymentRule paymentRule) {

	public CreateContactRequest {
		name = Normalize.person(name);
		phone = Normalize.phone(phone);
		email = Normalize.email(email);
	}
}

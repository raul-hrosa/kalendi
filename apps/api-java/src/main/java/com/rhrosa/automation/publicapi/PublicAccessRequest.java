package com.rhrosa.automation.publicapi;

import com.rhrosa.automation.common.validation.Normalize;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PublicAccessRequest(@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
		message = Normalize.EMAIL_MESSAGE) String email) {

	public PublicAccessRequest {
		email = Normalize.email(email);
	}
}

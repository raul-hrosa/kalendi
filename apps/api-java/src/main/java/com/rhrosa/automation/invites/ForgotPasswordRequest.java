package com.rhrosa.automation.invites;

import com.rhrosa.automation.common.validation.Normalize;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ForgotPasswordRequest(@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
		message = Normalize.EMAIL_MESSAGE) String email) {

	public ForgotPasswordRequest {
		email = Normalize.email(email);
	}
}

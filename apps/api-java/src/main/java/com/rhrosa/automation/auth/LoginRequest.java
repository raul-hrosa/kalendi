package com.rhrosa.automation.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Corpo do login. O e-mail é aparado e vai para minúsculas, como no contrato. */
public record LoginRequest(@NotBlank(message = "Informe o e-mail") @Email(message = "E-mail inválido") String email,
		@NotBlank(message = "Informe a senha") @Size(max = 200) String password) {

	public LoginRequest {
		email = email == null ? null : email.trim().toLowerCase();
	}
}

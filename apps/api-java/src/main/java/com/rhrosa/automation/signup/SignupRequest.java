package com.rhrosa.automation.signup;

import java.util.Locale;

import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;
import com.rhrosa.automation.tenant.Slugs;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cadastro do psicólogo. O endereço (slug) é opcional; sem ele, sai do nome. Slug reservado ou já usado é 409 (não
 * 400): o formato está certo, o endereço é que não está livre.
 */
public record SignupRequest(@NotNull(message = "Informe seu nome") @PersonName(max = 80) String name,
		@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
				message = "E-mail inválido") String email,
		@NotNull(message = "Informe a senha") @Size(min = 8, max = 72,
				message = "Use entre 8 e 72 caracteres") String password,
		@Size(min = 3, max = 40, message = "Use entre 3 e 40 caracteres") @Pattern(regexp = Slugs.FORMAT,
				message = Slugs.FORMAT_MESSAGE) String slug) {

	public SignupRequest {
		name = Normalize.person(name);
		email = Normalize.email(email);
		slug = slug == null ? null : slug.trim().toLowerCase(Locale.ROOT);
	}
}

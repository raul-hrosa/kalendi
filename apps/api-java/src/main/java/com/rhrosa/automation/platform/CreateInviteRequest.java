package com.rhrosa.automation.platform;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.common.validation.Normalize;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record CreateInviteRequest(
		@NotNull(message = "Informe o e-mail") @Pattern(regexp = Normalize.EMAIL_REGEX,
				message = Normalize.EMAIL_MESSAGE) String email,
		MembershipRole role) {

	CreateInviteRequest {
		email = Normalize.email(email);
		role = role == null ? MembershipRole.ADMIN : role;
	}
}

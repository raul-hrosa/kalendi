package com.rhrosa.automation.conversations;

import java.util.UUID;

import com.rhrosa.automation.auth.User;

/** Quem fez algo, como o painel mostra (contrato userRefSchema). */
public record UserRef(UUID id, String name) {

	public static UserRef of(User user) {
		return user == null ? null : new UserRef(user.getId(), user.getName());
	}
}

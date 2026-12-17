package com.rhrosa.automation.invites;

import com.rhrosa.automation.common.validation.Normalize;
import com.rhrosa.automation.common.validation.PersonName;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** O nome é obrigatório só quando a conta ainda não existe. Conta existente: no convite é a senha atual. */
public record AcceptInviteRequest(@PersonName String name,
		@NotNull(message = "Informe a senha") @Size(min = 8, max = 200,
				message = "Use entre 8 e 200 caracteres") String password) {

	public AcceptInviteRequest {
		name = Normalize.person(name);
	}
}

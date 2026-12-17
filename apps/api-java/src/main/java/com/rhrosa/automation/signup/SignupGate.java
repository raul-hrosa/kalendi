package com.rhrosa.automation.signup;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.config.AppProperties;

/**
 * Se qualquer pessoa pode criar conta em /cadastro. O que o dono pedir em SIGNUP_ENABLED vence; sem pedido, o
 * cadastro fica aberto fora de produção e fechado em produção (o piloto entra só por convite do console). Só o
 * texto "true" abre: um erro de digitação nunca deixa a porta aberta.
 */
@Component
public class SignupGate {

	private final boolean open;

	SignupGate(AppProperties app, @Value("${app.signup-enabled:}") String explicit) {
		this.open = explicit == null || explicit.isBlank() ? !app.production() : "true".equalsIgnoreCase(explicit.trim());
	}

	public boolean isOpen() {
		return open;
	}
}

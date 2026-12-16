package com.rhrosa.automation.common.error;

/** Mensagens fixas de 401/403, usadas pelo advice e pelos handlers do Spring Security. */
public final class ErrorMessages {

	public static final String UNAUTHENTICATED = "Não autenticado";
	public static final String ACCESS_DENIED = "Acesso negado";

	private ErrorMessages() {
	}
}

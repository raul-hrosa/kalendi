package com.rhrosa.automation.common.error;

/** Códigos estáveis de erro para o frontend (os mesmos de packages/contracts/src/errors.ts). */
public enum ErrorCode {
	VALIDATION_FAILED,
	NOT_FOUND,
	UNAUTHORIZED,
	FORBIDDEN,
	TENANT_SUSPENDED,
	/** Rota de empresa chamada sem empresa ativa no token. */
	TENANT_REQUIRED,
	SLOT_UNAVAILABLE,
	WINDOW_CLOSED,
	CONFLICT,
	RATE_LIMITED,
	/** Assinatura vencida ou cancelada: o painel fica só para leitura. */
	SUBSCRIPTION_REQUIRED,
	INVITE_EXPIRED,
	INVITE_USED,
	INTERNAL
}

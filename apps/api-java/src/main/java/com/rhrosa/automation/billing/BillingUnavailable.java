package com.rhrosa.automation.billing;

import org.springframework.http.HttpStatus;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

/** O 503 que o painel mostra quando o provedor de cobrança não responde ou não está configurado. */
final class BillingUnavailable {

	static final String MESSAGE = "A cobrança não está disponível agora. Tente de novo em alguns minutos.";

	private BillingUnavailable() {
	}

	static AppException exception() {
		return new AppException(ErrorCode.INTERNAL, MESSAGE, HttpStatus.SERVICE_UNAVAILABLE, null);
	}
}

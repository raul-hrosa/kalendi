package com.rhrosa.automation.common.error;

import org.springframework.http.HttpStatus;

/** Código e mensagem de erro da API para um status HTTP (mesmo mapeamento do NestJS). */
final class HttpStatusErrors {

	private HttpStatusErrors() {
	}

	/** Status HTTP conhecido; códigos fora do padrão contam como erro interno. */
	static HttpStatus resolve(int code) {
		HttpStatus status = HttpStatus.resolve(code);
		return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
	}

	static ErrorCode codeFor(HttpStatus status) {
		return switch (status) {
			case BAD_REQUEST -> ErrorCode.VALIDATION_FAILED;
			case UNAUTHORIZED -> ErrorCode.UNAUTHORIZED;
			case FORBIDDEN -> ErrorCode.FORBIDDEN;
			case NOT_FOUND -> ErrorCode.NOT_FOUND;
			case CONFLICT -> ErrorCode.CONFLICT;
			case TOO_MANY_REQUESTS -> ErrorCode.RATE_LIMITED;
			default -> ErrorCode.INTERNAL;
		};
	}

	static String messageFor(HttpStatus status) {
		if (status.is5xxServerError()) {
			return "Erro interno";
		}
		return switch (status) {
			case BAD_REQUEST -> "Requisição inválida";
			case NOT_FOUND -> "Recurso não encontrado";
			case METHOD_NOT_ALLOWED -> "Método não permitido";
			case UNSUPPORTED_MEDIA_TYPE -> "Tipo de conteúdo não suportado";
			default -> status.getReasonPhrase();
		};
	}
}

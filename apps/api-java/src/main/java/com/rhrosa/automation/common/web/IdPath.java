package com.rhrosa.automation.common.web;

import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;

/** Identificador na URL: se não for um UUID, o registro não existe (404, não 400). */
public final class IdPath {

	private static final Pattern UUID_FORMAT = Pattern
			.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", Pattern.CASE_INSENSITIVE);

	private IdPath() {
	}

	public static UUID parse(String value) {
		if (value == null || !UUID_FORMAT.matcher(value).matches()) {
			throw notFound("Registro");
		}
		return UUID.fromString(value);
	}

	/** 404 com a mensagem do recurso: "Serviço não encontrado". */
	public static AppException notFound(String what) {
		return new AppException(ErrorCode.NOT_FOUND, what + " não encontrado", HttpStatus.NOT_FOUND, null);
	}
}

package com.rhrosa.automation.common.error;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;

/** Acumula erros por campo e os lança juntos como 400 VALIDATION_FAILED, com {@code details: [{path, message}]}. */
public final class FieldErrors {

	private final List<Map<String, String>> errors = new ArrayList<>();

	public FieldErrors add(String path, String message) {
		errors.add(Map.of("path", path, "message", message));
		return this;
	}

	public List<Map<String, String>> details() {
		return List.copyOf(errors);
	}

	public boolean isEmpty() {
		return errors.isEmpty();
	}

	public void throwIfAny() {
		if (!errors.isEmpty()) {
			throw failure(errors);
		}
	}

	/** Para {@code throw errors.throwNow()}: lança já e deixa o compilador ver o fim do fluxo. */
	public AppException throwNow() {
		return failure(errors);
	}

	public static AppException failure(List<Map<String, String>> details) {
		return new AppException(ErrorCode.VALIDATION_FAILED, "Dados inválidos", HttpStatus.BAD_REQUEST, details);
	}
}

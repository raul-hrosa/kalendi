package com.rhrosa.automation.common.error;

import org.springframework.http.HttpStatus;

/** Erro de negócio com código estável para o frontend. */
public class AppException extends RuntimeException {

	private final ErrorCode code;
	private final HttpStatus status;
	private final transient Object details;

	public AppException(ErrorCode code, String message) {
		this(code, message, HttpStatus.BAD_REQUEST, null);
	}

	public AppException(ErrorCode code, String message, HttpStatus status, Object details) {
		super(message);
		this.code = code;
		this.status = status;
		this.details = details;
	}

	public ErrorCode code() {
		return code;
	}

	public HttpStatus status() {
		return status;
	}

	public Object details() {
		return details;
	}
}

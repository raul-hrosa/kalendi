package com.rhrosa.automation.common.error;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import jakarta.persistence.EntityNotFoundException;

/**
 * Toda resposta de erro sai no formato ApiError. Erros inesperados viram 500 genérico:
 * a causa real vai só para o log.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(AppException.class)
	ResponseEntity<ApiError> app(AppException ex) {
		var response = ResponseEntity.status(ex.status());
		if (ex.status() == HttpStatus.TOO_MANY_REQUESTS && ex.details() instanceof Map<?, ?> map
				&& map.get("retryAfterSeconds") instanceof Number seconds) {
			response.header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds.longValue()));
		}
		return response.body(ApiError.of(ex.code(), ex.getMessage(), ex.details()));
	}

	@ExceptionHandler(DuplicateKeyException.class)
	ResponseEntity<Object> duplicate() {
		return error(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Registro duplicado");
	}

	@ExceptionHandler({ EntityNotFoundException.class, EmptyResultDataAccessException.class })
	ResponseEntity<Object> notFound() {
		return error(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Registro não encontrado");
	}

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<Object> denied() {
		return error(HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN, ErrorMessages.ACCESS_DENIED);
	}

	@ExceptionHandler(AuthenticationException.class)
	ResponseEntity<Object> unauthenticated() {
		return error(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, ErrorMessages.UNAUTHENTICATED);
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Object> unexpected(Exception ex) {
		log.error("Erro inesperado", ex);
		return error(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL, "Erro interno");
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<Map<String, String>> fields = ex.getBindingResult().getFieldErrors().stream()
				.map(f -> Map.of("field", f.getField(), "message", String.valueOf(f.getDefaultMessage()))).toList();
		return error(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Dados inválidos", fields);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		return error(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Dados inválidos");
	}

	/** Demais exceções do Spring MVC (404, 405, JSON ilegível...): mapeadas pelo status, como no NestJS. */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		HttpStatus status = HttpStatusErrors.resolve(statusCode.value());
		if (status.is5xxServerError()) {
			log.error("Erro do framework", ex);
		}
		return error(status, HttpStatusErrors.codeFor(status), HttpStatusErrors.messageFor(status));
	}

	private static ResponseEntity<Object> error(HttpStatus status, ErrorCode code, String message) {
		return error(status, code, message, null);
	}

	private static ResponseEntity<Object> error(HttpStatus status, ErrorCode code, String message, Object details) {
		return ResponseEntity.status(status).body(ApiError.of(code, message, details));
	}
}

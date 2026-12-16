package com.rhrosa.automation.support;

import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.contacts.ContactRepository;

import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * Rotas só de teste, compartilhadas por todos os ITs: ficam no component scan, então todos usam o mesmo
 * contexto do Spring (cada contexto extra custa um boot completo).
 */
@RestController
public class TestRoutes {

	record Payload(@NotBlank String name) {
	}

	private final ContactRepository contacts;

	TestRoutes(ContactRepository contacts) {
		this.contacts = contacts;
	}

	// --- formato de erro ---

	@GetMapping("/api/v1/_test/app")
	String app() {
		throw new AppException(ErrorCode.SLOT_UNAVAILABLE, "Horário indisponível", HttpStatus.CONFLICT,
				Map.of("slot", "10:00"));
	}

	@PostMapping("/api/v1/_test/validate")
	String validate(@Valid @RequestBody Payload body) {
		return body.name();
	}

	@GetMapping("/api/v1/_test/boom")
	String boom() {
		throw new IllegalStateException("segredo interno do servidor");
	}

	@GetMapping("/api/v1/_test/rate")
	String rate() {
		throw new AppException(ErrorCode.RATE_LIMITED, "Muitas tentativas", HttpStatus.TOO_MANY_REQUESTS,
				Map.of("retryAfterSeconds", 30));
	}

	@GetMapping("/api/v1/_test/dup")
	String dup() {
		throw new DuplicateKeyException("duplicate key value violates unique constraint");
	}

	@GetMapping("/api/v1/_test/missing")
	String missing() {
		throw new EntityNotFoundException("x");
	}

	@GetMapping("/api/v1/_test/empty")
	String empty() {
		throw new EmptyResultDataAccessException(1);
	}

	// --- filtros HTTP ---

	@GetMapping("/api/v1/_t/ok")
	String ok() {
		return "ok";
	}

	@PostMapping({ "/api/v1/_t/ok", "/api/v1/channels/whatsapp/webhook", "/api/v1/billing/webhook" })
	String okPost() {
		return "ok";
	}

	// --- autenticação ---

	@GetMapping("/api/v1/platform/_t/ping")
	String platformPing() {
		return "pong";
	}

	// --- isolamento por tenant ---

	@GetMapping("/api/v1/_t/visible-contacts")
	long visibleContacts() {
		return contacts.count();
	}
}

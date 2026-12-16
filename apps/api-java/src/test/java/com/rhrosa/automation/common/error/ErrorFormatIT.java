package com.rhrosa.automation.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.support.PostgresIT;

import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@Import(ErrorFormatIT.TestRoutes.class)
@WithMockUser
class ErrorFormatIT extends PostgresIT {

	record Payload(@NotBlank String name) {
	}

	@RestController
	@RequestMapping("/api/v1/_test")
	static class TestRoutes {
		@GetMapping("/app")
		String app() {
			throw new AppException(ErrorCode.SLOT_UNAVAILABLE, "Horário indisponível", HttpStatus.CONFLICT,
					java.util.Map.of("slot", "10:00"));
		}

		@PostMapping("/validate")
		String validate(@Valid @RequestBody Payload body) {
			return body.name();
		}

		@GetMapping("/boom")
		String boom() {
			throw new IllegalStateException("segredo interno do servidor");
		}

		@GetMapping("/rate")
		String rate() {
			throw new AppException(ErrorCode.RATE_LIMITED, "Muitas tentativas", HttpStatus.TOO_MANY_REQUESTS,
					java.util.Map.of("retryAfterSeconds", 30));
		}

		@GetMapping("/dup")
		String dup() {
			throw new DuplicateKeyException("duplicate key value violates unique constraint");
		}

		@GetMapping("/missing")
		String missing() {
			throw new EntityNotFoundException("x");
		}

		@GetMapping("/empty")
		String empty() {
			throw new EmptyResultDataAccessException(1);
		}
	}

	@Autowired
	MockMvc mvc;

	@Test
	void appExceptionKeepsCodeStatusAndDetails() throws Exception {
		mvc.perform(get("/api/v1/_test/app")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("SLOT_UNAVAILABLE"))
				.andExpect(jsonPath("$.error.message").value("Horário indisponível"))
				.andExpect(jsonPath("$.error.details.slot").value("10:00"));
	}

	@Test
	void validationFailureIs400WithFieldDetails() throws Exception {
		mvc.perform(post("/api/v1/_test/validate").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.error.details[0].field").value("name"));
	}

	@Test
	void malformedJsonIs400NotFiveHundred() throws Exception {
		mvc.perform(post("/api/v1/_test/validate").contentType(MediaType.APPLICATION_JSON).content("{nao é json"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
	}

	@Test
	void emptyBodyOnRequiredBodyIs400() throws Exception {
		mvc.perform(post("/api/v1/_test/validate").contentType(MediaType.APPLICATION_JSON))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
	}

	@Test
	void unknownRouteIs404NotFound() throws Exception {
		mvc.perform(get("/api/v1/nao-existe")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
	}

	@Test
	void statusToCodeMapping() throws Exception {
		mvc.perform(post("/api/v1/_test/app")).andExpect(status().isMethodNotAllowed())
				.andExpect(jsonPath("$.error.code").value("INTERNAL"));
	}

	@Test
	void unexpectedExceptionIs500GenericAndDoesNotLeak() throws Exception {
		mvc.perform(get("/api/v1/_test/boom")).andExpect(status().isInternalServerError())
				.andExpect(content().json("{\"error\":{\"code\":\"INTERNAL\",\"message\":\"Erro interno\"}}", true));
	}

	@Test
	void rateLimitedSetsRetryAfter() throws Exception {
		mvc.perform(get("/api/v1/_test/rate")).andExpect(status().isTooManyRequests())
				.andExpect(header().string("Retry-After", "30"))
				.andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));
	}

	@Test
	void dataIntegrityDuplicateIs409() throws Exception {
		mvc.perform(get("/api/v1/_test/dup")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT"))
				.andExpect(jsonPath("$.error.message").value("Registro duplicado"));
	}

	@Test
	void entityNotFoundIs404() throws Exception {
		mvc.perform(get("/api/v1/_test/missing")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Registro não encontrado"));
		mvc.perform(get("/api/v1/_test/empty")).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
	}

	@Test
	@WithAnonymousUser
	void unauthenticatedIs401WithApiError() throws Exception {
		mvc.perform(get("/api/v1/_test/app"))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
	}
}

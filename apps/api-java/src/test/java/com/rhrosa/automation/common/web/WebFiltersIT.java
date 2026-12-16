package com.rhrosa.automation.common.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.support.PostgresIT;

@Import(WebFiltersIT.TestRoutes.class)
@WithMockUser
class WebFiltersIT extends PostgresIT {

	private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
	private static final String SITE = "http://localhost:3000";

	@RestController
	static class TestRoutes {
		@GetMapping("/api/v1/_t/ok")
		String ok() {
			return "ok";
		}

		@PostMapping({ "/api/v1/_t/ok", "/api/v1/channels/whatsapp/webhook", "/api/v1/billing/webhook" })
		String okPost() {
			return "ok";
		}
	}

	@Autowired
	MockMvc mvc;

	// --- request id ---

	@Test
	void echoesSafeRequestId() throws Exception {
		mvc.perform(get("/api/v1/_t/ok").header("x-request-id", "abc-123_X"))
				.andExpect(header().string("x-request-id", "abc-123_X"));
	}

	@Test
	void replacesUnsafeRequestId() throws Exception {
		for (String unsafe : new String[] { "tem espaço", "abc\r\nSet-Cookie: x=1", "a".repeat(65) }) {
			mvc.perform(get("/api/v1/_t/ok").header("x-request-id", unsafe))
					.andExpect(header().string("x-request-id", matchesPattern(UUID_PATTERN)));
		}
	}

	@Test
	void generatesRequestIdWhenAbsent() throws Exception {
		mvc.perform(get("/api/v1/_t/ok")).andExpect(header().string("x-request-id", matchesPattern(UUID_PATTERN)));
	}

	// --- cabeçalhos de segurança ---

	@Test
	void setsSecurityHeadersOutsideDocs() throws Exception {
		mvc.perform(get("/api/v1/_t/ok")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("X-Frame-Options", "DENY"))
				.andExpect(header().string("Referrer-Policy", "no-referrer"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
				.andExpect(header().doesNotExist("Strict-Transport-Security"));
	}

	@Test
	void docsPathHasNoCspNorNoStore() throws Exception {
		mvc.perform(get("/api/docs/x")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().doesNotExist("Content-Security-Policy"))
				.andExpect(header().string("Cache-Control", not(containsString("no-store"))));
	}

	@Test
	@WithMockUser
	void securityHeadersAlsoOnErrors() throws Exception {
		mvc.perform(get("/api/v1/nao-existe")).andExpect(status().isNotFound())
				.andExpect(header().string("X-Frame-Options", "DENY"));
	}

	// --- verificação de origem ---

	@Test
	void postWithForeignOriginIs403() throws Exception {
		mvc.perform(post("/api/v1/_t/ok").header("Origin", "https://evil.example"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
	}

	@Test
	void postWithSameOriginPasses() throws Exception {
		for (String origin : new String[] { SITE, SITE + "/", "HTTP://LOCALHOST:3000" }) {
			mvc.perform(post("/api/v1/_t/ok").header("Origin", origin)).andExpect(status().isOk());
		}
	}

	@Test
	void postWithOriginNullIs403() throws Exception {
		mvc.perform(post("/api/v1/_t/ok").header("Origin", "null")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
	}

	@Test
	void postWithoutOriginPasses() throws Exception {
		mvc.perform(post("/api/v1/_t/ok")).andExpect(status().isOk());
	}

	@Test
	void webhookPrefixesAreExempt() throws Exception {
		mvc.perform(post("/api/v1/channels/whatsapp/webhook").header("Origin", "https://graph.facebook.com"))
				.andExpect(status().isOk());
		mvc.perform(post("/api/v1/billing/webhook").header("Origin", "https://asaas.example"))
				.andExpect(status().isOk());
	}

	// --- tamanho do corpo ---

	@Test
	void bodyOver100KbIs413() throws Exception {
		mvc.perform(post("/api/v1/_t/ok").contentType(MediaType.APPLICATION_JSON).content(new byte[200_000]))
				.andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
	}

	@Test
	void bodyUnderLimitPasses() throws Exception {
		mvc.perform(post("/api/v1/_t/ok").contentType(MediaType.APPLICATION_JSON).content(new byte[50_000]))
				.andExpect(status().isOk());
	}

	// --- CORS ---

	@Test
	void corsAllowsConfiguredOriginWithCredentials() throws Exception {
		mvc.perform(get("/api/v1/_t/ok").header("Origin", SITE))
				.andExpect(header().string("Access-Control-Allow-Origin", SITE))
				.andExpect(header().string("Access-Control-Allow-Credentials", "true"));
	}

	@Test
	void corsRejectsOtherOriginWithoutHeaders() throws Exception {
		mvc.perform(get("/api/v1/_t/ok").header("Origin", "https://evil.example")).andExpect(status().isForbidden())
				.andExpect(header().string("Access-Control-Allow-Origin", nullValue()));
	}
}

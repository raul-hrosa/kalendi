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
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@WithMockUser
class WebFiltersIT extends PostgresIT {

	private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
	private static final String SITE = "http://localhost:3000";
	private static final String OK = "/api/v1/_t/ok";
	private static final String EVIL = "https://evil.example";

	@Autowired
	MockMvc mvc;

	// --- request id ---

	@Test
	void echoesSafeRequestId() throws Exception {
		mvc.perform(get(OK).header("x-request-id", "abc-123_X"))
				.andExpect(header().string("x-request-id", "abc-123_X"));
	}

	@Test
	void replacesUnsafeRequestId() throws Exception {
		for (String unsafe : new String[] { "tem espaço", "abc\r\nSet-Cookie: x=1", "a".repeat(65) }) {
			mvc.perform(get(OK).header("x-request-id", unsafe))
					.andExpect(header().string("x-request-id", matchesPattern(UUID_PATTERN)));
		}
	}

	@Test
	void generatesRequestIdWhenAbsent() throws Exception {
		mvc.perform(get(OK)).andExpect(header().string("x-request-id", matchesPattern(UUID_PATTERN)));
	}

	// --- cabeçalhos de segurança ---

	@Test
	void setsSecurityHeadersOutsideDocs() throws Exception {
		mvc.perform(get(OK)).andExpect(header().string("X-Content-Type-Options", "nosniff"))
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
	void securityHeadersAlsoOnErrors() throws Exception {
		mvc.perform(get("/api/v1/nao-existe")).andExpect(status().isNotFound())
				.andExpect(header().string("X-Frame-Options", "DENY"));
	}

	// --- verificação de origem ---

	@Test
	void postWithForeignOriginIs403() throws Exception {
		mvc.perform(post(OK).header("Origin", EVIL))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
	}

	@Test
	void postWithSameOriginPasses() throws Exception {
		for (String origin : new String[] { SITE, SITE + "/", "HTTP://LOCALHOST:3000" }) {
			mvc.perform(post(OK).header("Origin", origin)).andExpect(status().isOk());
		}
	}

	@Test
	void postWithOriginNullIs403() throws Exception {
		mvc.perform(post(OK).header("Origin", "null")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
	}

	@Test
	void postWithoutOriginPasses() throws Exception {
		mvc.perform(post(OK)).andExpect(status().isOk());
	}

	@Test
	void webhookPrefixesAreExempt() throws Exception {
		// passa pela checagem de origem; quem recusa, sem assinatura, é o próprio webhook
		mvc.perform(post("/api/v1/channels/whatsapp/webhook").header("Origin", "https://graph.facebook.com"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.error.message").value("Assinatura inválida"));
		mvc.perform(post("/api/v1/billing/webhook").header("Origin", "https://asaas.example"))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.message").value("Token inválido"));
	}

	// --- tamanho do corpo ---

	@Test
	void bodyOver100KbIs413() throws Exception {
		mvc.perform(post(OK).contentType(MediaType.APPLICATION_JSON).content(new byte[200_000]))
				.andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
	}

	@Test
	void bodyUnderLimitPasses() throws Exception {
		mvc.perform(post(OK).contentType(MediaType.APPLICATION_JSON).content(new byte[50_000]))
				.andExpect(status().isOk());
	}

	// --- CORS ---

	@Test
	void corsAllowsConfiguredOriginWithCredentials() throws Exception {
		mvc.perform(get(OK).header("Origin", SITE))
				.andExpect(header().string("Access-Control-Allow-Origin", SITE))
				.andExpect(header().string("Access-Control-Allow-Credentials", "true"));
	}

	@Test
	void corsRejectsOtherOriginWithoutHeaders() throws Exception {
		mvc.perform(get(OK).header("Origin", EVIL)).andExpect(status().isForbidden())
				.andExpect(header().string("Access-Control-Allow-Origin", nullValue()));
	}
}

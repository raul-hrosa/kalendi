package com.rhrosa.automation.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

/** Contexto de produção: docs desligadas (DOCS_ENABLED em branco, como no .env.example) e HSTS ligado. */
@ActiveProfiles("production")
@TestPropertySource(properties = { "app.node-env=production", "DOCS_ENABLED=" })
@WithMockUser
class DocsProductionIT extends PostgresIT {

	@Autowired
	MockMvc mvc;

	@Test
	void hstsIsSentInProduction() throws Exception {
		mvc.perform(get("/api/v1/nao-existe"))
				.andExpect(header().string("Strict-Transport-Security", "max-age=31536000; includeSubDomains"));
	}

	@Test
	void docsDisabledInProductionEvenForAuthenticatedUsers() throws Exception {
		mvc.perform(get("/api/docs/json")).andExpect(status().isNotFound());
		mvc.perform(get("/api/docs")).andExpect(status().isNotFound());
		mvc.perform(get("/api/swagger-ui/index.html")).andExpect(status().isNotFound());
	}
}

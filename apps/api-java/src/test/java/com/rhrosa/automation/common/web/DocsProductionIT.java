package com.rhrosa.automation.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@ActiveProfiles("production")
@TestPropertySource(properties = "app.node-env=production")
@WithAnonymousUser
class DocsProductionIT extends PostgresIT {

	@Autowired
	MockMvc mvc;

	@Test
	void docsDisabledInProductionByDefault() throws Exception {
		mvc.perform(get("/api/docs/json")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/docs")).andExpect(status().isUnauthorized());
		mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
	}
}

package com.rhrosa.automation.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@TestPropertySource(properties = "app.node-env=production")
@WithMockUser
class HstsProductionIT extends PostgresIT {

	@Autowired
	MockMvc mvc;

	@Test
	void hstsOnlyInProduction() throws Exception {
		mvc.perform(get("/api/v1/nao-existe")).andExpect(header().string("Strict-Transport-Security",
				"max-age=31536000; includeSubDomains"));
	}
}

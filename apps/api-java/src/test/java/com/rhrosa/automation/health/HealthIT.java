package com.rhrosa.automation.health;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@WithAnonymousUser
class HealthIT extends PostgresIT {

	@Autowired
	MockMvc mvc;

	@Test
	void returnsOkWhenDatabaseUpWithoutCredentials() throws Exception {
		mvc.perform(get("/api/v1/health")).andExpect(status().isOk())
				.andExpect(content().json("{\"status\":\"ok\",\"database\":\"ok\"}", true));
	}

	@Test
	@WithMockUser
	void actuatorIsNotExposedEvenToAuthenticatedUsers() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isNotFound());
		mvc.perform(get("/actuator")).andExpect(status().isNotFound());
	}
}

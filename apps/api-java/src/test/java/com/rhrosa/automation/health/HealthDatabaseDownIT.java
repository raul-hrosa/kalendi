package com.rhrosa.automation.health;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@WithAnonymousUser
class HealthDatabaseDownIT extends PostgresIT {

	@Autowired
	MockMvc mvc;

	@MockitoBean
	DatabaseProbe probe;

	@Test
	void returns503WhenDatabaseDown() throws Exception {
		doThrow(new IllegalStateException("conexão recusada")).when(probe).ping();

		mvc.perform(get("/api/v1/health")).andExpect(status().isServiceUnavailable())
				.andExpect(content().json(
						"{\"error\":{\"code\":\"INTERNAL\",\"message\":\"Banco indisponível\"}}", true));
	}
}

package com.rhrosa.automation.signup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

/** Cadastro fechado (o piloto é por convite): ninguém cria conta sozinho. */
@TestPropertySource(properties = "app.signup-enabled=false")
class SignupClosedIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;

	@Test
	void signupIsRefusedWithoutCreatingAnything() throws Exception {
		String email = "fechado." + System.nanoTime() + "@exemplo.com";
		mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).header("Origin", "http://localhost:3000")
				.content("{\"name\":\"Helena Souza\",\"email\":\"" + email + "\",\"password\":\"uma-senha-forte-1\"}"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.error.message").value("O cadastro é feito por convite."));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email)).isZero();
	}

	@Test
	void theStatusTellsTheScreensThatSignupIsClosed() throws Exception {
		mvc.perform(get("/api/v1/auth/signup-status")).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
	}
}

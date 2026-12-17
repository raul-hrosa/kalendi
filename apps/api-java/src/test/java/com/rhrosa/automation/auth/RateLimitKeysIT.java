package com.rhrosa.automation.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

/** O e-mail de quem tenta entrar ou recuperar a senha nunca fica em claro nas chaves de limite de taxa. */
class RateLimitKeysIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;

	private List<String> keysMentioning(String email) {
		return jdbc.queryForList("SELECT key FROM rate_limits WHERE position(? in lower(key)) > 0", String.class,
				email.toLowerCase());
	}

	@Test
	void aFailedLoginKeepsTheEmailOutOfTheKeys() throws Exception {
		String email = "quem.tenta." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
		for (int i = 0; i < 3; i++) {
			mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"" + email + "\",\"password\":\"errada-123456\"}").with(r -> {
						r.setRemoteAddr("198.51.100." + (int) (Math.random() * 200));
						return r;
					}));
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE key LIKE 'login:email:%'", Integer.class))
				.isPositive();
		assertThat(keysMentioning(email)).isEmpty();
	}

	@Test
	void aPasswordRecoveryRequestKeepsTheEmailOutOfTheKeys() throws Exception {
		String email = "esqueceu." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
		mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}"));
		// o trabalho corre depois da resposta
		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).untilAsserted(() -> assertThat(
				jdbc.queryForObject("SELECT count(*) FROM rate_limits WHERE key LIKE 'forgot:email:%'", Integer.class))
				.isPositive());
		assertThat(keysMentioning(email)).isEmpty();
	}

	@Test
	void theSameEmailStillSharesOneCounterRegardlessOfCase() throws Exception {
		String email = "Mesma." + UUID.randomUUID().toString().substring(0, 8) + "@Exemplo.com";
		for (String variant : List.of(email, email.toLowerCase(), email.toUpperCase())) {
			mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
					.content("{\"email\":\"" + variant + "\"}"));
		}
		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).untilAsserted(() -> assertThat(
				jdbc.queryForObject("SELECT max(hits) FROM rate_limits WHERE key LIKE 'forgot:email:%'", Integer.class))
				.isGreaterThanOrEqualTo(3));
	}
}

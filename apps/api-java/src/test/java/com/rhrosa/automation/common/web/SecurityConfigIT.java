package com.rhrosa.automation.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;

import com.rhrosa.automation.support.PostgresIT;

@WithAnonymousUser
class SecurityConfigIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	UserDetailsService users;

	@Test
	void unknownRouteWithoutCredentialsIs401WithApiError() throws Exception {
		mvc.perform(get("/api/v1/qualquer-coisa")).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
	}

	@Test
	void healthIsPublic() throws Exception {
		mvc.perform(get("/api/v1/health")).andExpect(status().isOk());
	}

	@Test
	void docsAvailableOutsideProduction() throws Exception {
		mvc.perform(get("/api/docs/json")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists());
	}

	@Test
	void swaggerUiIsReachableWithoutCredentials() throws Exception {
		var first = mvc.perform(get("/api/docs")).andReturn().getResponse();
		assertThat(first.getStatus()).isBetween(200, 399);
		String target = first.getRedirectedUrl();
		assertThat(target).as("a UI fica atrás de um redirecionamento").isNotNull();

		mvc.perform(get(target)).andExpect(status().isOk())
				.andExpect(header().doesNotExist("Content-Security-Policy"));
	}

	@Test
	void noSessionCookieIsEverSet() throws Exception {
		var response = mvc.perform(get("/api/v1/health")).andReturn().getResponse();

		assertThat(response.getHeaders("Set-Cookie")).isEmpty();
		assertThat(response.getCookies()).isEmpty();
	}

	@Test
	void noInMemoryDefaultUserExists() {
		assertThatThrownBy(() -> users.loadUserByUsername("user")).isInstanceOf(UsernameNotFoundException.class);
	}
}

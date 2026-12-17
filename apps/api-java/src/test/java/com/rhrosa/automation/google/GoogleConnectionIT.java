package com.rhrosa.automation.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.GoogleApiStub;
import com.rhrosa.automation.support.PostgresIT;

class GoogleConnectionIT extends PostgresIT {

	private static final String BASE = "/api/v1/integrations/google";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void clean() {
		GoogleApiStub.reset();
	}

	private String stateFrom(String consentUrl) {
		for (String pair : URI.create(consentUrl).getRawQuery().split("&")) {
			if (pair.startsWith("state=")) {
				return URLDecoder.decode(pair.substring(6), StandardCharsets.UTF_8);
			}
		}
		throw new AssertionError("sem state em " + consentUrl);
	}

	private String connect(Session s) throws Exception {
		String url = mvc.perform(post(BASE + "/connect").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return com.jayway.jsonpath.JsonPath.read(url, "$.url");
	}

	private MvcResult callback(Session s, String code, String state) throws Exception {
		var req = get(BASE + "/callback").header("Authorization", s.bearer());
		if (code != null) {
			req.param("code", code);
		}
		if (state != null) {
			req.param("state", state);
		}
		return mvc.perform(req).andReturn();
	}

	private static String redirectOf(MvcResult r) {
		return r.getResponse().getRedirectedUrl();
	}

	private Map<String, Object> row(UUID tenantId) {
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT google_email, refresh_token_sealed, status::text AS status FROM google_connections WHERE tenant_id = ?", tenantId);
		return rows.isEmpty() ? null : rows.get(0);
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get(BASE + "/status")).andExpect(status().isUnauthorized());
		mvc.perform(post(BASE + "/connect")).andExpect(status().isUnauthorized());
		mvc.perform(delete(BASE)).andExpect(status().isUnauthorized());
	}

	@Test
	void statusStartsNotConnectedAndAvailable() throws Exception {
		Session s = fx.session();
		mvc.perform(get(BASE + "/status").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.status").value("NOT_CONNECTED"))
				.andExpect(jsonPath("$.googleEmail").value((Object) null));
	}

	@Test
	void connectReturnsTheConsentUrlWithASignedState() throws Exception {
		Session s = fx.session();
		String url = connect(s);
		assertThat(url).startsWith(GoogleApiStub.url() + "/auth?").contains("client_id=test-google-client").contains("access_type=offline");
		assertThat(stateFrom(url).split("\\.")).hasSize(3);
	}

	@Test
	void onlyAnAdminCanConnectOrDisconnect() throws Exception {
		Session admin = fx.session();
		Session agent = fx.sessionIn(admin.tenant(), MembershipRole.AGENT);
		mvc.perform(post(BASE + "/connect").header("Authorization", agent.bearer())).andExpect(status().isForbidden());
		mvc.perform(delete(BASE).header("Authorization", agent.bearer())).andExpect(status().isForbidden());
		// ver o estado, qualquer um da equipe pode
		mvc.perform(get(BASE + "/status").header("Authorization", agent.bearer())).andExpect(status().isOk());
	}

	@Test
	void theCallbackStoresTheSealedRefreshTokenAndRedirectsToTheSettings() throws Exception {
		Session s = fx.session();
		GoogleApiStub.googleEmail = "ana@gmail.com";
		String state = stateFrom(connect(s));
		MvcResult r = callback(s, "codigo", state);
		assertThat(redirectOf(r)).isEqualTo("http://localhost:3000/painel/settings?google=conectado");
		Map<String, Object> row = row(s.tenant().getId());
		assertThat(row.get("google_email")).isEqualTo("ana@gmail.com");
		assertThat(row.get("status")).isEqualTo("CONNECTED");
		String sealed = (String) row.get("refresh_token_sealed");
		assertThat(sealed).startsWith("v1.").doesNotContain("rt-");
		assertThat(ChannelSecrets.decrypt(sealed, CHANNEL_SECRETS_KEY)).startsWith("rt-");
		mvc.perform(get(BASE + "/status").header("Authorization", s.bearer())).andExpect(jsonPath("$.status").value("CONNECTED"))
				.andExpect(jsonPath("$.googleEmail").value("ana@gmail.com"));
	}

	@Test
	void connectingAgainReplacesTheTokenAndClearsABrokenStatus() throws Exception {
		Session s = fx.session();
		callback(s, "c1", stateFrom(connect(s)));
		jdbc.update("UPDATE google_connections SET status = CAST('BROKEN' AS \"GoogleConnectionStatus\") WHERE tenant_id = ?", s.tenant().getId());
		GoogleApiStub.googleEmail = "outra@gmail.com";
		callback(s, "c2", stateFrom(connect(s)));
		assertThat(row(s.tenant().getId())).containsEntry("status", "CONNECTED").containsEntry("google_email", "outra@gmail.com");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM google_connections WHERE tenant_id = ?", Integer.class, s.tenant().getId())).isEqualTo(1);
	}

	@Test
	void aBadCodeMissingParamsOrForgedStateRedirectWithAnErrorAndStoreNothing() throws Exception {
		Session s = fx.session();
		String state = stateFrom(connect(s));
		String error = "http://localhost:3000/painel/settings?google=erro";
		assertThat(redirectOf(callback(s, null, state))).isEqualTo(error);
		assertThat(redirectOf(callback(s, "c", null))).isEqualTo(error);
		assertThat(redirectOf(callback(s, "c", "lixo"))).isEqualTo(error);
		// o estado tem a audiência errada
		assertThat(redirectOf(callback(s, "c", forgedState(s, "outra-audiencia", 600)))).isEqualTo(error);
		assertThat(redirectOf(callback(s, "c", forgedState(s, "google-state", -10)))).isEqualTo(error);
		// o Google recusa o código
		GoogleApiStub.script("POST", "/token", 400, "{\"error\":\"invalid_grant\"}");
		assertThat(redirectOf(callback(s, "ruim", state))).isEqualTo(error);
		assertThat(row(s.tenant().getId())).isNull();
	}

	@Test
	void aStateIssuedForAnotherUserOrCompanyIsRefused() throws Exception {
		Session a = fx.session();
		Session b = fx.session();
		String stateOfA = stateFrom(connect(a));
		assertThat(redirectOf(callback(b, "c", stateOfA))).endsWith("google=erro");
		assertThat(row(b.tenant().getId())).isNull();
		assertThat(row(a.tenant().getId())).isNull();
		// o outro usuário da mesma empresa também não aproveita o estado de quem pediu
		Session colleague = fx.sessionIn(a.tenant(), MembershipRole.ADMIN);
		assertThat(redirectOf(callback(colleague, "c", stateOfA))).endsWith("google=erro");
	}

	@Test
	void anAgentCannotFinishAConnection() throws Exception {
		Session admin = fx.session();
		Session agent = fx.sessionIn(admin.tenant(), MembershipRole.AGENT);
		String state = stateFrom(connect(admin));
		assertThat(redirectOf(callback(agent, "c", state))).endsWith("google=erro");
		assertThat(row(admin.tenant().getId())).isNull();
	}

	@Test
	void disconnectingRevokesAtGoogleAndDeletesTheConnection() throws Exception {
		Session s = fx.session();
		callback(s, "c", stateFrom(connect(s)));
		mvc.perform(delete(BASE).header("Authorization", s.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		assertThat(row(s.tenant().getId())).isNull();
		assertThat(GoogleApiStub.calls("POST", "/revoke")).hasSize(1);
		// sem conexão, desconectar não faz nada
		mvc.perform(delete(BASE).header("Authorization", s.bearer())).andExpect(status().isOk());
		assertThat(GoogleApiStub.calls("POST", "/revoke")).hasSize(1);
	}

	@Test
	void connectionsDoNotLeakBetweenCompanies() throws Exception {
		Session a = fx.session();
		Session b = fx.session();
		callback(a, "c", stateFrom(connect(a)));
		mvc.perform(get(BASE + "/status").header("Authorization", b.bearer())).andExpect(jsonPath("$.status").value("NOT_CONNECTED"));
		mvc.perform(delete(BASE).header("Authorization", b.bearer())).andExpect(status().isOk());
		assertThat(row(a.tenant().getId())).isNotNull();
	}

	private String forgedState(Session s, String audience, int ttlSeconds) throws Exception {
		JWTClaimsSet claims = new JWTClaimsSet.Builder().audience(audience).claim("tid", s.tenant().getId().toString())
				.claim("uid", s.user().getId().toString()).issueTime(new Date())
				.expirationTime(new Date(System.currentTimeMillis() + ttlSeconds * 1000L)).build();
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
		jwt.sign(new MACSigner(JWT_SECRET.substring("app.jwt-secret=".length()).getBytes(StandardCharsets.UTF_8)));
		return jwt.serialize();
	}
}

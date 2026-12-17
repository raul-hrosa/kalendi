package com.rhrosa.automation.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.tenant.Tenant;

class AuthIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	TokenService tokens;

	private static String freshIp() {
		return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
	}

	private MockHttpServletRequestBuilder login(String email, String password, String ip) {
		return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
				.with(r -> {
					r.setRemoteAddr(ip);
					return r;
				});
	}

	private static String tokenFrom(MvcResult result) {
		String header = result.getResponse().getHeader("Set-Cookie");
		assertThat(header).as("Set-Cookie").isNotNull();
		return header.substring("rhrosa_session=".length(), header.indexOf(';'));
	}

	private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder req, String token) {
		return req.header("Authorization", "Bearer " + token);
	}

	private String loginToken(User user) throws Exception {
		return tokenFrom(mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp())).andReturn());
	}

	// --- login ---

	@Test
	void loginWithASingleActiveTenantEntersItAndSetsAHardenedCookie() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);

		MvcResult result = mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.user.email").value(user.getEmail()))
				.andExpect(jsonPath("$.user.platformRole").doesNotExist())
				.andExpect(jsonPath("$.activeTenant.tenantId").value(tenant.getId().toString()))
				.andExpect(jsonPath("$.activeTenant.businessType").value("PSYCHOLOGIST"))
				.andExpect(jsonPath("$.activeTenant.role").value("ADMIN"))
				.andExpect(jsonPath("$.memberships.length()").value(1))
				.andExpect(jsonPath("$.expiresAt").value(org.hamcrest.Matchers.matchesPattern(
						"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z")))
				.andReturn();

		String cookie = result.getResponse().getHeader("Set-Cookie");
		assertThat(cookie).contains("HttpOnly", "SameSite=Lax", "Path=/", "Max-Age=4");
		assertThat(cookie).doesNotContain("Secure");
		assertThat(result.getResponse().getContentAsString()).doesNotContain(tokenFrom(result));
		PanelClaims claims = tokens.verify(tokenFrom(result)).orElseThrow();
		assertThat(claims.userId()).isEqualTo(user.getId());
		assertThat(claims.tenantId()).isEqualTo(tenant.getId());
		assertThat(fx.auditCount("auth.login", user.getId())).isEqualTo(1);
	}

	@Test
	void loginAcceptsTheEmailInAnyCaseWithSpaces() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.AGENT);
		mvc.perform(login("  " + user.getEmail().toUpperCase() + " ", AuthFixtures.PASSWORD, freshIp()))
				.andExpect(status().isOk());
	}

	@Test
	void loginWithSeveralTenantsLeavesTheChoiceToTheFrontend() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		fx.link(user, fx.tenant(), MembershipRole.AGENT);
		MvcResult result = mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.memberships.length()").value(2))
				.andReturn();
		assertThat(tokens.verify(tokenFrom(result)).orElseThrow().tenantId()).isNull();
	}

	@Test
	void wrongPasswordAndUnknownEmailGetTheSameGenericAnswer() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		String wrong = mvc.perform(login(user.getEmail(), "errada", freshIp())).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error.code").value("UNAUTHORIZED")).andReturn().getResponse()
				.getContentAsString();
		String unknown = mvc.perform(login("ninguem-" + UUID.randomUUID() + "@x.com", "errada", freshIp()))
				.andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
		assertThat(wrong).isEqualTo(unknown).contains("E-mail ou senha inválidos");
	}

	@Test
	void aSuspendedSingleTenantBlocksLogin() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);
		fx.suspend(tenant);
		mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp())).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("TENANT_SUSPENDED"));
	}

	@Test
	void aUserWithoutAnyTenantIsRefusedUnlessPlatformAdmin() throws Exception {
		User user = fx.user();
		mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp())).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		fx.makePlatformAdmin(user);
		mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp())).andExpect(status().isOk())
				.andExpect(jsonPath("$.user.platformRole").value("ADMIN"))
				.andExpect(jsonPath("$.activeTenant").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void invalidBodiesAreValidationErrors() throws Exception {
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"nao-e-email\",\"password\":\"x\"}")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest());
	}

	// --- limite de tentativas ---

	@Test
	void fiveFailuresForTheSameEmailAndIpBlockEvenTheRightPassword() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		String ip = freshIp();
		for (int i = 0; i < 5; i++) {
			mvc.perform(login(user.getEmail(), "errada", ip)).andExpect(status().isUnauthorized());
		}
		mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, ip)).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error.code").value("RATE_LIMITED"))
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
						.exists("Retry-After"));
		// Outro IP não é afetado, e ninguém trava a conta de outra pessoa só digitando o e-mail dela.
		mvc.perform(login(user.getEmail(), AuthFixtures.PASSWORD, freshIp())).andExpect(status().isOk());
		assertThat(fx.auditCount("auth.login_throttled", user.getId())).isEqualTo(1);
	}

	@Test
	void anIpIsLimitedToTenAttemptsPerWindow() throws Exception {
		String ip = freshIp();
		for (int i = 0; i < 10; i++) {
			mvc.perform(login("a" + i + "-" + UUID.randomUUID() + "@x.com", "x", ip))
					.andExpect(status().isUnauthorized());
		}
		mvc.perform(login("outro-" + UUID.randomUUID() + "@x.com", "x", ip)).andExpect(status().isTooManyRequests());
	}

	// --- sessão (/me) ---

	@Test
	void meNeedsAToken() throws Exception {
		mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
		mvc.perform(asUser(get("/api/v1/auth/me"), "lixo")).andExpect(status().isUnauthorized());
	}

	@Test
	void meWorksWithTheCookieAndWithBearer() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);
		String token = loginToken(user);
		mvc.perform(get("/api/v1/auth/me").cookie(new jakarta.servlet.http.Cookie("rhrosa_session", token)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(user.getId().toString()))
				.andExpect(jsonPath("$.activeTenant.tenantId").value(tenant.getId().toString()));
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isOk());
	}

	@Test
	void meWorksWithoutAnActiveTenant() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		mvc.perform(asUser(get("/api/v1/auth/me"), loginToken(user))).andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant").value(org.hamcrest.Matchers.nullValue()));
	}

	// --- rotas de empresa ---

	@Test
	void tenantRoutesNeedAnActiveTenant() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), loginToken(user))).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("TENANT_REQUIRED"));
	}

	@Test
	void aRemovedMembershipLosesAccessImmediately() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);
		String token = loginToken(user);
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isOk());
		fx.removeLink(user, tenant);
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		// Em rota de sessão, o vínculo removido só deixa a sessão sem empresa ativa.
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void aSuspendedTenantLosesAccessImmediately() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);
		String token = loginToken(user);
		fx.suspend(tenant);
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("TENANT_SUSPENDED"));
	}

	@Test
	void aDeletedUserIsUnauthorized() throws Exception {
		User user = fx.user();
		Tenant tenant = fx.tenant();
		fx.link(user, tenant, MembershipRole.ADMIN);
		String token = tokens.sign(user.getId(), tenant.getId()).token();
		fx.deleteUser(user);
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isUnauthorized());
	}

	@Test
	void theTenantOfTheTokenScopesTheData() throws Exception {
		User a = fx.user();
		User b = fx.user();
		Tenant tenantA = fx.tenant();
		Tenant tenantB = fx.tenant();
		fx.link(a, tenantA, MembershipRole.ADMIN);
		fx.link(b, tenantB, MembershipRole.ADMIN);
		String tokenA = loginToken(a);
		String tokenB = loginToken(b);
		com.rhrosa.automation.common.tenant.TenantContext.runAs(tenantA.getId(), () -> {
			contacts.save(new com.rhrosa.automation.contacts.Contact("Da A", "+5511" + (long) (Math.random() * 1e9)));
			return null;
		});
		long seenByA = Long.parseLong(mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), tokenA)).andReturn()
				.getResponse().getContentAsString());
		long seenByB = Long.parseLong(mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), tokenB)).andReturn()
				.getResponse().getContentAsString());
		assertThat(seenByA).isGreaterThanOrEqualTo(1);
		assertThat(seenByB).isZero();
	}

	@Autowired
	com.rhrosa.automation.contacts.ContactRepository contacts;

	// --- switch-tenant ---

	@Test
	void switchTenantIssuesANewTokenForTheChosenTenant() throws Exception {
		User user = fx.user();
		Tenant first = fx.tenant();
		Tenant second = fx.tenant();
		fx.link(user, first, MembershipRole.ADMIN);
		fx.link(user, second, MembershipRole.AGENT);
		MvcResult result = mvc.perform(asUser(post("/api/v1/auth/switch-tenant").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tenantId\":\"" + second.getId() + "\"}"), loginToken(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant.tenantId").value(second.getId().toString()))
				.andExpect(jsonPath("$.activeTenant.role").value("AGENT")).andReturn();
		assertThat(tokens.verify(tokenFrom(result)).orElseThrow().tenantId()).isEqualTo(second.getId());
		assertThat(fx.auditCount("auth.tenant_switched", user.getId())).isEqualTo(1);
	}

	@Test
	void switchTenantRefusesTenantsWithoutMembershipAndSuspendedOnes() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		Tenant foreign = fx.tenant();
		Tenant suspended = fx.tenant();
		fx.link(user, suspended, MembershipRole.ADMIN);
		fx.suspend(suspended);
		String token = loginToken(user);
		mvc.perform(asUser(post("/api/v1/auth/switch-tenant").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tenantId\":\"" + foreign.getId() + "\"}"), token)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		mvc.perform(asUser(post("/api/v1/auth/switch-tenant").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tenantId\":\"" + suspended.getId() + "\"}"), token)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("TENANT_SUSPENDED"));
		mvc.perform(asUser(post("/api/v1/auth/switch-tenant").contentType(MediaType.APPLICATION_JSON)
				.content("{\"tenantId\":\"nao-uuid\"}"), token)).andExpect(status().isBadRequest());
	}

	// --- logout ---

	@Test
	void logoutClearsTheCookieAndRevokesEarlierTokens() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		String token = loginToken(user);
		Thread.sleep(1100); // o iat tem precisão de segundo
		MvcResult out = mvc.perform(asUser(post("/api/v1/auth/logout"), token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.ok").value(true)).andReturn();
		assertThat(out.getResponse().getHeader("Set-Cookie")).contains("rhrosa_session=;", "Max-Age=0");
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isUnauthorized());
		assertThat(fx.auditCount("auth.logout", user.getId())).isEqualTo(1);
	}

	@Test
	void logoutWithoutAValidTokenIsHarmless() throws Exception {
		mvc.perform(post("/api/v1/auth/logout")).andExpect(status().isOk());
		mvc.perform(asUser(post("/api/v1/auth/logout"), "lixo")).andExpect(status().isOk());
	}

	@Test
	void tokensIssuedBeforeTheRevocationInstantAreRejected() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		String token = loginToken(user);
		fx.revokeSessionsAt(user, "now() + interval '1 hour'");
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isUnauthorized());
		fx.revokeSessionsAt(user, "now() - interval '1 hour'");
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isOk());
	}

	// --- plataforma e suporte ---

	@Test
	void platformRoutesNeedAPlatformAdmin() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		mvc.perform(asUser(get("/api/v1/platform/_t/ping"), loginToken(user))).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		fx.makePlatformAdmin(user);
		mvc.perform(asUser(get("/api/v1/platform/_t/ping"), loginToken(user))).andExpect(status().isOk());
	}

	@Test
	void aSupportSessionEntersTheTenantWithoutMembershipAndCanBeEnded() throws Exception {
		User operator = fx.user();
		fx.makePlatformAdmin(operator);
		Tenant tenant = fx.tenant();
		String token = tokens.signSupport(operator.getId(), tenant.getId(), "chamado 42").token();

		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isOk());
		mvc.perform(asUser(get("/api/v1/auth/me"), token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant.tenantId").value(tenant.getId().toString()))
				.andExpect(jsonPath("$.activeTenant.role").value("ADMIN"))
				.andExpect(jsonPath("$.supportSession.reason").value("chamado 42"));

		MvcResult ended = mvc.perform(asUser(post("/api/v1/auth/support-session/end"), token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activeTenant").value(org.hamcrest.Matchers.nullValue()))
				.andReturn();
		assertThat(tokens.verify(tokenFrom(ended)).orElseThrow().support()).isNull();
		assertThat(fx.auditCount("support.session_ended", operator.getId())).isEqualTo(1);
	}

	@Test
	void aSupportTokenOfSomeoneWhoIsNotAPlatformAdminIsRejected() throws Exception {
		User notAdmin = fx.user();
		Tenant tenant = fx.tenant();
		String token = tokens.signSupport(notAdmin.getId(), tenant.getId(), "x").token();
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isUnauthorized());
	}

	@Test
	void aSupportSessionIntoASuspendedTenantIsRefusedOnTenantRoutes() throws Exception {
		User operator = fx.user();
		fx.makePlatformAdmin(operator);
		Tenant tenant = fx.tenant();
		String token = tokens.signSupport(operator.getId(), tenant.getId(), "x").token();
		fx.suspend(tenant);
		mvc.perform(asUser(get("/api/v1/_t/visible-contacts"), token)).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("TENANT_SUSPENDED"));
	}

	@Test
	void endingSupportOnANormalSessionIsForbidden() throws Exception {
		User user = fx.user();
		fx.link(user, fx.tenant(), MembershipRole.ADMIN);
		mvc.perform(asUser(post("/api/v1/auth/support-session/end"), loginToken(user)))
				.andExpect(status().isForbidden());
	}
}

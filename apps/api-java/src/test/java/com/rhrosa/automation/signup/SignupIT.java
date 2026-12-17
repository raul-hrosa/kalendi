package com.rhrosa.automation.signup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.RecordingMailer;

class SignupIT extends PostgresIT {

	static final String PASSWORD = "uma-senha-forte-1";
	private static final Pattern TOKEN = Pattern.compile("/verificar-email\\?token=([\\w-]+)");

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	PasswordEncoder encoder;
	@Autowired
	RecordingMailer mailer;

	@BeforeEach
	void clean() {
		mailer.reset();
		jdbc.update("DELETE FROM rate_limits");
	}

	private static String unique() {
		return UUID.randomUUID().toString().substring(0, 8);
	}

	private static String ip() {
		return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
	}

	private static String body(String name, String email, String password, String slug) {
		StringBuilder json = new StringBuilder("{\"name\":\"").append(name).append("\",\"email\":\"").append(email)
				.append("\",\"password\":\"").append(password).append('"');
		if (slug != null) {
			json.append(",\"slug\":\"").append(slug).append('"');
		}
		return json.append('}').toString();
	}

	private static String validBody() {
		return body("Helena Souza", "helena." + unique() + "@exemplo.com", PASSWORD, null);
	}

	private MockHttpServletRequestBuilder signup(String json, String ip) {
		return post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).content(json).with(r -> {
			r.setRemoteAddr(ip);
			return r;
		});
	}

	private MockHttpServletRequestBuilder signup(String json) {
		return signup(json, ip());
	}

	private List<MailMessage> awaitMail(String email) {
		await().atMost(java.time.Duration.ofSeconds(5)).until(() -> !mailer.sentTo(email).isEmpty());
		return mailer.sentTo(email);
	}

	private List<MailMessage> awaitMails(String email, int count) {
		await().atMost(java.time.Duration.ofSeconds(5)).until(() -> mailer.sentTo(email).size() >= count);
		return mailer.sentTo(email);
	}

	private static String tokenIn(MailMessage message) {
		Matcher m = TOKEN.matcher(message.text());
		assertThat(m.find()).as("link no e-mail: " + message.text()).isTrue();
		return m.group(1);
	}

	private MockHttpServletRequestBuilder verify(String token) {
		return post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + token + "\"}");
	}

	private static String sha256(String value) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8")));
	}

	@Test
	void theStatusTellsTheScreensThatSignupIsOpenOutsideProduction() throws Exception {
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/auth/signup-status"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
	}

	@Test
	void theFreeTrialLastsThirtyDays() throws Exception {
		String email = "trial." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Helena Souza", email, PASSWORD, null))).andExpect(status().isCreated());
		java.time.Instant ends = jdbc.queryForObject("SELECT s.trial_ends_at FROM subscriptions s JOIN tenant_memberships m "
				+ "ON m.tenant_id = s.tenant_id JOIN users u ON u.id = m.user_id WHERE u.email = ?",
				java.sql.Timestamp.class, email).toInstant();
		assertThat(ends).isBetween(java.time.Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS).minusSeconds(120),
				java.time.Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS).plusSeconds(120));
	}

	@Test
	void createsUserCompanyAdminLinkSessionAndTheVerificationMail() throws Exception {
		String email = "helena." + unique() + "@exemplo.com";
		MvcResult result = mvc.perform(signup(body("Helena Souza", email, PASSWORD, null))).andExpect(status().isCreated())
				.andExpect(jsonPath("$.user.email").value(email)).andExpect(jsonPath("$.user.name").value("Helena Souza"))
				.andExpect(jsonPath("$.activeTenant.businessType").value("PSYCHOLOGIST"))
				.andExpect(jsonPath("$.activeTenant.role").value("ADMIN")).andExpect(jsonPath("$.memberships.length()").value(1))
				.andReturn();

		String cookie = result.getResponse().getHeader("Set-Cookie");
		assertThat(cookie).startsWith("rhrosa_session=").contains("HttpOnly");
		String token = cookie.substring("rhrosa_session=".length(), cookie.indexOf(';'));
		mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/auth/me")
				.header("Authorization", "Bearer " + token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.user.email").value(email));

		// O teste grátis já nasce com o item do plano (no preço de hoje) e o primeiro fato do histórico.
		UUID tenantId = jdbc.queryForObject("SELECT m.tenant_id FROM tenant_memberships m JOIN users u ON u.id = m.user_id "
				+ "WHERE u.email = ?", UUID.class, email);
		Map<String, Object> item = jdbc.queryForMap("SELECT kind, item_key, price_cents, ends_at FROM subscription_items "
				+ "WHERE tenant_id = ?", tenantId);
		assertThat(item.get("kind")).isEqualTo("PLAN");
		assertThat(item.get("item_key")).isEqualTo("BASIC");
		assertThat(item.get("price_cents")).isEqualTo(jdbc.queryForObject("SELECT monthly_price_cents FROM plans WHERE key = 'BASIC'", Integer.class));
		assertThat(item.get("ends_at")).isNull();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription_events WHERE tenant_id = ? AND type = 'trial_started'",
				Integer.class, tenantId)).isEqualTo(1);

		Map<String, Object> user = jdbc.queryForMap("SELECT id, password_hash, email_verified_at FROM users WHERE email = ?", email);
		assertThat(user.get("email_verified_at")).isNull();
		assertThat(encoder.matches(PASSWORD, (String) user.get("password_hash"))).isTrue();

		assertThat(awaitMail(email)).hasSize(1);
		MailMessage mail = mailer.sentTo(email).get(0);
		assertThat(mail.text()).contains("/verificar-email?token=").doesNotContain(PASSWORD);
		assertThat(tokenIn(mail)).hasSizeGreaterThanOrEqualTo(20);

		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk());
	}

	@Test
	void provisionsTheWholePsychologistCompanyFromTheTemplate() throws Exception {
		String email = "prov." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Paulo Prado", email, PASSWORD, "psi-" + unique()))).andExpect(status().isCreated());
		UUID tenantId = jdbc.queryForObject("SELECT m.tenant_id FROM tenant_memberships m JOIN users u ON u.id = m.user_id "
				+ "WHERE u.email = ?", UUID.class, email);

		assertThat(jdbc.queryForObject("SELECT business_type::text FROM tenants WHERE id = ?", String.class, tenantId))
				.isEqualTo("PSYCHOLOGIST");
		Map<String, Object> plan = jdbc.queryForMap("SELECT plan::text AS plan, monthly_price_cents, included_messages, setup_fee_cents "
				+ "FROM tenant_plans WHERE tenant_id = ?", tenantId);
		assertThat(plan).containsEntry("plan", "ESSENTIAL").containsEntry("monthly_price_cents", 1990)
				.containsEntry("included_messages", 0).containsEntry("setup_fee_cents", 0);
		Map<String, Object> sub = jdbc.queryForMap("SELECT status::text AS status, plan_key::text AS plan_key, "
				+ "trial_ends_at > now() + interval '29 days' AS far, trial_ends_at < now() + interval '31 days' AS near "
				+ "FROM subscriptions WHERE tenant_id = ?", tenantId);
		assertThat(sub).containsEntry("status", "TRIAL").containsEntry("plan_key", "BASIC").containsEntry("far", true)
				.containsEntry("near", true);
		assertThat(jdbc.queryForMap("SELECT name, duration_minutes, price FROM services WHERE tenant_id = ?", tenantId))
				.containsEntry("name", "Sessão").containsEntry("duration_minutes", 50);
		assertThat(jdbc.queryForObject("SELECT slot_interval_minutes FROM tenant_settings WHERE tenant_id = ?", Integer.class,
				tenantId)).isEqualTo(60);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'auth.signup' AND tenant_id = ?",
				Integer.class, tenantId)).isEqualTo(1);
	}

	@Test
	void storesTheEmailLowercaseAndRefusesTheSameEmailInAnotherCase() throws Exception {
		String email = "Ana." + unique() + "@Exemplo.com";
		mvc.perform(signup(body("Ana Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email.toLowerCase())).isEqualTo(1);
		mvc.perform(signup(body("Ana Lima", email.toUpperCase(), PASSWORD, null))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT")).andExpect(jsonPath("$.error.details[0].path").value("email"));
	}

	@Test
	void requiresPasswordNameAndEmailInTheContractFormat() throws Exception {
		String ok = "x." + unique() + "@exemplo.com";
		for (String json : List.of(body("Helena Souza", ok, "1234567", null), body("Helena Souza", ok, "x".repeat(73), null),
				body("A", ok, PASSWORD, null), body("Helena123", ok, PASSWORD, null), body("Helena@@", ok, PASSWORD, null),
				body("Helena Souza", "sem-arroba", PASSWORD, null), body("Helena Souza", "sem-ponto@dominio", PASSWORD, null),
				"{}")) {
			mvc.perform(signup(json)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		}
	}

	@Test
	void reservedOrTakenSlugIs409AndNothingIsLeftBehind() throws Exception {
		String mine = "psi-" + unique();
		mvc.perform(signup(body("Helena Souza", "a." + unique() + "@exemplo.com", PASSWORD, mine))).andExpect(status().isCreated());
		mvc.perform(signup(body("Helena Souza", "b." + unique() + "@exemplo.com", PASSWORD, "admin"))).andExpect(status().isConflict());

		String lostEmail = "c." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Helena Souza", lostEmail, PASSWORD, mine))).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT")).andExpect(jsonPath("$.error.details[0].path").value("slug"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, lostEmail)).isZero();
		assertThat(mailer.sentTo(lostEmail)).isEmpty();

		for (String bad : List.of("AB", "com espaço", "-ab", "a--b")) {
			mvc.perform(signup(body("Helena Souza", "d." + unique() + "@exemplo.com", PASSWORD, bad)))
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	void withoutASlugTwoSignupsWithTheSameNameGetDistinctAddresses() throws Exception {
		String name = "Marcos Teste " + unique().replaceAll("\\d", "x");
		String first = "m1." + unique() + "@exemplo.com";
		String second = "m2." + unique() + "@exemplo.com";
		mvc.perform(signup(body(name, first, PASSWORD, null))).andExpect(status().isCreated());
		mvc.perform(signup(body(name, second, PASSWORD, null))).andExpect(status().isCreated());
		String a = jdbc.queryForObject("SELECT t.slug FROM tenants t JOIN tenant_memberships m ON m.tenant_id = t.id "
				+ "JOIN users u ON u.id = m.user_id WHERE u.email = ?", String.class, first);
		String b = jdbc.queryForObject("SELECT t.slug FROM tenants t JOIN tenant_memberships m ON m.tenant_id = t.id "
				+ "JOIN users u ON u.id = m.user_id WHERE u.email = ?", String.class, second);
		assertThat(a).isNotEqualTo(b);
		assertThat(b).endsWith("-2");
	}

	@Test
	void aNameThatCannotBecomeAnAddressFallsBackToAValidDefault() throws Exception {
		String email = "n." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Zé", email, PASSWORD, null))).andExpect(status().isCreated());
		String slug = jdbc.queryForObject("SELECT t.slug FROM tenants t JOIN tenant_memberships m ON m.tenant_id = t.id "
				+ "JOIN users u ON u.id = m.user_id WHERE u.email = ?", String.class, email);
		assertThat(slug).matches("^[a-z0-9]+(-[a-z0-9]+)*$").hasSizeGreaterThanOrEqualTo(3);
	}

	@Test
	void theSixthAttemptFromTheSameIpInAnHourIsBlocked() throws Exception {
		String ip = ip();
		for (int i = 0; i < 5; i++) {
			mvc.perform(signup(validBody(), ip)).andExpect(status().isCreated());
		}
		mvc.perform(signup(validBody(), ip)).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error.code").value("RATE_LIMITED"));
	}

	@Test
	void theVerificationTokenIsStoredOnlyAsAHashAndWorksOnce() throws Exception {
		String email = "v." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Vera Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		String token = tokenIn(awaitMail(email).get(0));

		String stored = jdbc.queryForObject("SELECT v.token_hash FROM email_verifications v JOIN users u ON u.id = v.user_id "
				+ "WHERE u.email = ?", String.class, email);
		assertThat(stored).isEqualTo(sha256(token)).doesNotContain(token);

		mvc.perform(verify(token)).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
		mvc.perform(verify(token)).andExpect(status().isGone()).andExpect(jsonPath("$.error.code").value("INVITE_USED"));
	}

	@Test
	void anExpiredTokenIs410AndTheEmailStaysUnverified() throws Exception {
		String email = "e." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Eva Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		String token = tokenIn(awaitMail(email).get(0));
		jdbc.update("UPDATE email_verifications SET expires_at = now() - interval '1 second' "
				+ "WHERE user_id = (SELECT id FROM users WHERE email = ?)", email);

		mvc.perform(verify(token)).andExpect(status().isGone()).andExpect(jsonPath("$.error.code").value("INVITE_EXPIRED"));
		assertThat(jdbc.queryForObject("SELECT email_verified_at IS NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
	}

	@Test
	void unknownOrMalformedTokensAre404() throws Exception {
		mvc.perform(verify("a".repeat(43))).andExpect(status().isNotFound());
		mvc.perform(verify("curto")).andExpect(status().isNotFound());
	}

	@Test
	void twoSimultaneousVerificationsLetOnlyOneWin() throws Exception {
		String email = "w." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Wanda Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		String token = tokenIn(awaitMail(email).get(0));

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> call = () -> mvc.perform(verify(token)).andReturn().getResponse().getStatus();
			Future<Integer> a = pool.submit(call);
			Future<Integer> b = pool.submit(call);
			assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 410);
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void theWelcomeMailComesOnlyAfterTheEmailIsConfirmedWithTheHiddenCopyToTheOwner() throws Exception {
		String email = "w." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Wanda Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		MailMessage confirmation = awaitMail(email).get(0);
		assertThat(confirmation.bcc()).as("o e-mail de confirmação nunca leva a cópia (tem um link de acesso)").isNull();

		mvc.perform(verify(tokenIn(confirmation))).andExpect(status().isOk());

		MailMessage welcome = awaitMails(email, 2).get(1);
		assertThat(welcome.subject()).startsWith("Bem-vind");
		assertThat(welcome.bcc()).isEqualTo(PostgresIT.MAIL_BCC);
		assertThat(welcome.text()).contains("Wanda Lima").contains("/painel").doesNotContain(PASSWORD)
				.doesNotContain("verificar-email");
	}

	@Test
	void confirmingTheSameLinkTwiceSendsOnlyOneWelcome() throws Exception {
		String email = "d." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Dora Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		String token = tokenIn(awaitMail(email).get(0));

		mvc.perform(verify(token)).andExpect(status().isOk());
		awaitMails(email, 2);
		mvc.perform(verify(token)).andExpect(status().isGone());
		Thread.sleep(400);

		assertThat(mailer.sentTo(email)).hasSize(2);
	}

	@Test
	void aWelcomeMailFailureDoesNotUndoTheConfirmation() throws Exception {
		String email = "g." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Gabi Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		String token = tokenIn(awaitMail(email).get(0));

		mailer.failSends(true);
		mvc.perform(verify(token)).andExpect(status().isOk());

		assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE email = ?", Boolean.class, email)).isTrue();
	}

	@Test
	void aMailFailureDoesNotUndoTheSignup() throws Exception {
		mailer.failSends(true);
		String email = "f." + unique() + "@exemplo.com";
		mvc.perform(signup(body("Fábio Lima", email, PASSWORD, null))).andExpect(status().isCreated());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email)).isEqualTo(1);
	}
}

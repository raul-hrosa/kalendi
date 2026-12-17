package com.rhrosa.automation.invites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.RecordingMailer;

class InvitesIT extends PostgresIT {

	static final String NEW_PASSWORD = "senha-nova-forte-7";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	InvitesService invites;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	PasswordEncoder encoder;
	@Autowired
	RecordingMailer mailer;

	private static String email() {
		return "conv." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
	}

	private MockHttpServletRequestBuilder accept(String token, String json) {
		return post("/api/v1/auth/invites/" + token + "/accept").contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private static String pass(String password) {
		return "{\"password\":\"" + password + "\"}";
	}

	private InviteLink invite(Session admin, String email, MembershipRole role, InvitePurpose purpose) {
		return invites.create(admin.tenant().getId(), email, role, purpose, admin.user().getId());
	}

	@Test
	void describesAPendingInviteWithoutLeakingAnythingElse() throws Exception {
		Session admin = fx.session();
		String email = email();
		InviteLink link = invite(admin, email, MembershipRole.AGENT, InvitePurpose.INVITE);

		mvc.perform(get("/api/v1/auth/invites/" + link.token())).andExpect(status().isOk())
				.andExpect(jsonPath("$.purpose").value("INVITE")).andExpect(jsonPath("$.email").value(email))
				.andExpect(jsonPath("$.role").value("AGENT")).andExpect(jsonPath("$.tenant.name").value(admin.tenant().getName()))
				.andExpect(jsonPath("$.accountExists").value(false)).andExpect(jsonPath("$.name").doesNotExist())
				.andExpect(jsonPath("$.expiresAt").isString()).andExpect(jsonPath("$.token").doesNotExist());
		assertThat(link.url()).endsWith("/convite/" + link.token());
	}

	@Test
	void theTokenIsStoredOnlyAsAHash() {
		Session admin = fx.session();
		InviteLink link = invite(admin, email(), MembershipRole.ADMIN, InvitePurpose.INVITE);
		String stored = jdbc.queryForObject("SELECT token_hash FROM invites WHERE id = ?", String.class, link.id());
		assertThat(stored).hasSize(64).isNotEqualTo(link.token()).doesNotContain(link.token());
	}

	@Test
	void acceptingAnInviteCreatesTheUserAndTheLinkAndBurnsTheToken() throws Exception {
		Session admin = fx.session();
		String email = email();
		InviteLink link = invite(admin, email, MembershipRole.AGENT, InvitePurpose.INVITE);

		mvc.perform(accept(link.token(), pass(NEW_PASSWORD))).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("name"));

		mvc.perform(accept(link.token(), "{\"name\":\"Carla Dias\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.email").value(email))
				.andExpect(jsonPath("$.purpose").value("INVITE"));

		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, email)).isEqualTo("Carla Dias");
		assertThat(jdbc.queryForObject("SELECT m.role::text FROM tenant_memberships m JOIN users u ON u.id = m.user_id "
				+ "WHERE u.email = ? AND m.tenant_id = ?", String.class, email, admin.tenant().getId())).isEqualTo("AGENT");
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"password\":\"" + NEW_PASSWORD + "\"}")).andExpect(status().isOk());

		mvc.perform(accept(link.token(), "{\"name\":\"Carla Dias\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isGone()).andExpect(jsonPath("$.error.code").value("INVITE_USED"));
		mvc.perform(get("/api/v1/auth/invites/" + link.token())).andExpect(status().isGone());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'invite.accepted' AND tenant_id = ?",
				Integer.class, admin.tenant().getId())).isEqualTo(1);
	}

	@Test
	void aFirstInviteSendsTheWelcomeMailWithTheHiddenCopyToTheOwner() throws Exception {
		mailer.reset();
		Session admin = fx.session();
		String email = email();
		InviteLink link = invite(admin, email, MembershipRole.ADMIN, InvitePurpose.INVITE);

		mvc.perform(accept(link.token(), "{\"name\":\"Carla Dias\",\"password\":\"" + NEW_PASSWORD + "\"}")).andExpect(status().isOk());

		await().atMost(java.time.Duration.ofSeconds(5)).until(() -> !mailer.sentTo(email).isEmpty());
		MailMessage welcome = mailer.sentTo(email).get(0);
		assertThat(welcome.subject()).startsWith("Bem-vind");
		assertThat(welcome.bcc()).isEqualTo(PostgresIT.MAIL_BCC);
		assertThat(welcome.text()).contains("Carla Dias").contains("/painel").doesNotContain(NEW_PASSWORD)
				.doesNotContain(link.token());
	}

	@Test
	void anAdminCreatedByTheConsoleWithoutPasswordGetsTheWelcomeWhenItSetsThePassword() throws Exception {
		mailer.reset();
		Session admin = fx.session();
		String email = email();
		jdbc.update("INSERT INTO users (id, name, email) VALUES (?, 'Marina Reis', ?)", UUID.randomUUID(), email);
		InviteLink link = invite(admin, email, MembershipRole.ADMIN, InvitePurpose.INVITE);

		mvc.perform(accept(link.token(), pass(NEW_PASSWORD))).andExpect(status().isOk());

		await().atMost(java.time.Duration.ofSeconds(5)).until(() -> !mailer.sentTo(email).isEmpty());
		assertThat(mailer.sentTo(email).get(0).bcc()).isEqualTo(PostgresIT.MAIL_BCC);
		assertThat(mailer.sentTo(email).get(0).text()).contains("Marina Reis");
	}

	@Test
	void anExistingAccountJoiningAnotherCompanyOrResettingThePasswordGetsNoWelcome() throws Exception {
		mailer.reset();
		Session admin = fx.session();
		Session other = fx.session();
		InviteLink join = invite(admin, other.user().getEmail(), MembershipRole.AGENT, InvitePurpose.INVITE);
		mvc.perform(accept(join.token(), pass(AuthFixtures.PASSWORD))).andExpect(status().isOk());
		InviteLink reset = invite(other, other.user().getEmail(), MembershipRole.ADMIN, InvitePurpose.PASSWORD_RESET);
		mvc.perform(accept(reset.token(), pass(NEW_PASSWORD))).andExpect(status().isOk());
		Thread.sleep(400);

		assertThat(mailer.sentTo(other.user().getEmail())).isEmpty();
	}

	@Test
	void aWelcomeMailFailureDoesNotUndoTheInvite() throws Exception {
		Session admin = fx.session();
		String email = email();
		InviteLink link = invite(admin, email, MembershipRole.AGENT, InvitePurpose.INVITE);

		mailer.failSends(true);
		try {
			mvc.perform(accept(link.token(), "{\"name\":\"Rita Melo\",\"password\":\"" + NEW_PASSWORD + "\"}")).andExpect(status().isOk());
		} finally {
			mailer.failSends(false);
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email)).isEqualTo(1);
	}

	@Test
	void anExistingAccountConfirmsWithItsCurrentPasswordAndKeepsIt() throws Exception {
		Session admin = fx.session();
		Session other = fx.session();
		InviteLink link = invite(admin, other.user().getEmail(), MembershipRole.AGENT, InvitePurpose.INVITE);

		mvc.perform(get("/api/v1/auth/invites/" + link.token())).andExpect(jsonPath("$.accountExists").value(true))
				.andExpect(jsonPath("$.name").value(other.user().getName()));
		mvc.perform(accept(link.token(), pass("senha-errada-123"))).andExpect(status().isUnauthorized());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant_memberships WHERE user_id = ? AND tenant_id = ?",
				Integer.class, other.user().getId(), admin.tenant().getId())).isZero();

		mvc.perform(accept(link.token(), pass(AuthFixtures.PASSWORD))).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant_memberships WHERE user_id = ? AND tenant_id = ?",
				Integer.class, other.user().getId(), admin.tenant().getId())).isEqualTo(1);
		String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, other.user().getId());
		assertThat(encoder.matches(AuthFixtures.PASSWORD, hash)).isTrue();
	}

	@Test
	void aPasswordResetSetsTheNewPasswordAndKillsTheOpenSessions() throws Exception {
		Session session = fx.session();
		InviteLink link = invite(session, session.user().getEmail(), MembershipRole.ADMIN, InvitePurpose.PASSWORD_RESET);
		mvc.perform(get("/api/v1/auth/me").header("Authorization", session.bearer())).andExpect(status().isOk());
		Thread.sleep(1100); // o iat tem precisão de segundo: um token do mesmo segundo da revogação ainda passa

		mvc.perform(accept(link.token(), pass(NEW_PASSWORD))).andExpect(status().isOk())
				.andExpect(jsonPath("$.purpose").value("PASSWORD_RESET"));

		mvc.perform(get("/api/v1/auth/me").header("Authorization", session.bearer())).andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + session.user().getEmail() + "\",\"password\":\"" + AuthFixtures.PASSWORD + "\"}"))
				.andExpect(status().isUnauthorized());
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + session.user().getEmail() + "\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isOk());
		assertThat(fx.auditCount("user.password_reset", session.user().getId())).isEqualTo(1);
	}

	@Test
	void aPasswordResetForAnEmailWithoutAccountIsTreatedAsInvalid() throws Exception {
		Session admin = fx.session();
		InviteLink link = invite(admin, email(), MembershipRole.ADMIN, InvitePurpose.PASSWORD_RESET);
		mvc.perform(accept(link.token(), pass(NEW_PASSWORD))).andExpect(status().isNotFound());
	}

	@Test
	void expiredUnknownMalformedAndArchivedLinksAreRefused() throws Exception {
		Session admin = fx.session();
		InviteLink expired = invite(admin, email(), MembershipRole.AGENT, InvitePurpose.INVITE);
		jdbc.update("UPDATE invites SET expires_at = now() - interval '1 second' WHERE id = ?", expired.id());
		mvc.perform(get("/api/v1/auth/invites/" + expired.token())).andExpect(status().isGone())
				.andExpect(jsonPath("$.error.code").value("INVITE_EXPIRED"));
		mvc.perform(accept(expired.token(), "{\"name\":\"Ana Lima\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isGone());

		mvc.perform(get("/api/v1/auth/invites/" + "a".repeat(43))).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/auth/invites/curto")).andExpect(status().isNotFound());

		Session archived = fx.session();
		InviteLink link = invite(archived, email(), MembershipRole.AGENT, InvitePurpose.INVITE);
		jdbc.update("UPDATE tenants SET status = 'ARCHIVED' WHERE id = ?", archived.tenant().getId());
		mvc.perform(get("/api/v1/auth/invites/" + link.token())).andExpect(status().isNotFound());
	}

	@Test
	void aNewLinkForTheSameEmailAndPurposeInvalidatesThePreviousOne() throws Exception {
		Session admin = fx.session();
		String email = email();
		InviteLink first = invite(admin, email, MembershipRole.AGENT, InvitePurpose.INVITE);
		InviteLink second = invite(admin, email, MembershipRole.AGENT, InvitePurpose.INVITE);

		mvc.perform(accept(first.token(), "{\"name\":\"Ana Lima\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isGone());
		mvc.perform(accept(second.token(), "{\"name\":\"Ana Lima\",\"password\":\"" + NEW_PASSWORD + "\"}"))
				.andExpect(status().isOk());
	}

	@Test
	void thePasswordMustHaveBetween8And200Characters() throws Exception {
		Session admin = fx.session();
		InviteLink link = invite(admin, email(), MembershipRole.AGENT, InvitePurpose.INVITE);
		for (String bad : List.of("1234567", "x".repeat(201))) {
			mvc.perform(accept(link.token(), "{\"name\":\"Ana Lima\",\"password\":\"" + bad + "\"}"))
					.andExpect(status().isBadRequest());
		}
	}

	@Test
	void twoSimultaneousAcceptancesLetOnlyOneWin() throws Exception {
		Session admin = fx.session();
		InviteLink link = invite(admin, email(), MembershipRole.AGENT, InvitePurpose.INVITE);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> call = () -> mvc
					.perform(accept(link.token(), "{\"name\":\"Ana Lima\",\"password\":\"" + NEW_PASSWORD + "\"}"))
					.andReturn().getResponse().getStatus();
			Future<Integer> a = pool.submit(call);
			Future<Integer> b = pool.submit(call);
			assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 410);
		} finally {
			pool.shutdownNow();
		}
	}
}

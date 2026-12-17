package com.rhrosa.automation.publicapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;
import com.rhrosa.automation.support.RecordingMailer;

import jakarta.servlet.http.Cookie;

class PatientAreaIT extends PostgresIT {

	private static final Pattern TOKEN = Pattern.compile("token=([\\w-]+)");

	@Autowired
	MockMvc mvc;
	@Autowired
	PublicFixtures fx;
	@Autowired
	AuthFixtures auth;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	RecordingMailer mailer;

	@BeforeEach
	void clean() {
		mailer.reset();
		jdbc.update("DELETE FROM rate_limits");
	}

	private static Instant ahead(long hours) {
		return Instant.now().plus(Duration.ofHours(hours));
	}

	private static String tokenFrom(MailMessage m) {
		Matcher matcher = TOKEN.matcher(m.text());
		assertThat(matcher.find()).as(m.text()).isTrue();
		return matcher.group(1);
	}

	private MockHttpServletRequestBuilder access(Psychologist p, String email) {
		return post(p.base() + "/access").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\"}");
	}

	private MockHttpServletRequestBuilder exchange(String token) {
		return post("/api/v1/public/patient/session").contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + token + "\"}");
	}

	private String awaitToken(String email) {
		await().atMost(Duration.ofSeconds(5)).until(() -> !mailer.sentTo(email).isEmpty());
		return tokenFrom(mailer.sentTo(email).get(mailer.sentTo(email).size() - 1));
	}

	/** Pede o link, abre o token e devolve o cookie do paciente. */
	private Cookie enter(Psychologist p, String email) throws Exception {
		mvc.perform(access(p, email)).andExpect(status().isAccepted());
		MvcResult res = mvc.perform(exchange(awaitToken(email.toLowerCase()))).andExpect(status().isCreated()).andReturn();
		Cookie cookie = res.getResponse().getCookie("psy_patient");
		assertThat(cookie).isNotNull();
		return cookie;
	}

	@Test
	void aKnownAndAnUnknownEmailGetTheSameAnswerButOnlyTheKnownOneGetsALink() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "paciente@exemplo.com");
		String known = mvc.perform(access(p, "Paciente@Exemplo.com")).andExpect(status().isAccepted()).andReturn().getResponse()
				.getContentAsString();
		String unknown = mvc.perform(access(p, "ninguem@exemplo.com")).andExpect(status().isAccepted()).andReturn().getResponse()
				.getContentAsString();
		assertThat(unknown).isEqualTo(known);

		await().atMost(Duration.ofSeconds(5)).until(() -> !mailer.sent().isEmpty());
		Thread.sleep(400);
		assertThat(mailer.sent()).hasSize(1);
		assertThat(mailer.sent().get(0).subject()).isEqualTo("Seu link de acesso");
		assertThat(mailer.sent().get(0).to()).isEqualToIgnoringCase("paciente@exemplo.com");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM patient_access_tokens WHERE tenant_id = ?", Integer.class, p.tenantId()))
				.isEqualTo(1);
	}

	@Test
	void theTokenIsStoredOnlyAsAHash() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "hash@exemplo.com");
		mvc.perform(access(p, "hash@exemplo.com")).andExpect(status().isAccepted());
		String token = awaitToken("hash@exemplo.com");
		String stored = jdbc.queryForObject("SELECT token_hash FROM patient_access_tokens WHERE tenant_id = ?", String.class,
				p.tenantId());
		assertThat(stored).hasSize(64).doesNotContain(token);
	}

	@Test
	void theFourthRequestForTheSameEmailInAnHourIs429() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "limite@exemplo.com");
		List<Integer> statuses = new java.util.ArrayList<>();
		for (int i = 0; i < 4; i++) {
			statuses.add(mvc.perform(access(p, "limite@exemplo.com")).andReturn().getResponse().getStatus());
		}
		assertThat(statuses).containsExactly(202, 202, 202, 429);
	}

	@Test
	void theTokenWorksOnceAndTheSecondUseIs410() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "uso@exemplo.com");
		mvc.perform(access(p, "uso@exemplo.com")).andExpect(status().isAccepted());
		String token = awaitToken("uso@exemplo.com");

		MvcResult first = mvc.perform(exchange(token)).andExpect(status().isCreated()).andExpect(jsonPath("$.ok").value(true))
				.andExpect(jsonPath("$.slug").value(p.slug())).andReturn();
		Cookie cookie = first.getResponse().getCookie("psy_patient");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getMaxAge()).isEqualTo(30 * 24 * 60 * 60);
		mvc.perform(exchange(token)).andExpect(status().isGone()).andExpect(jsonPath("$.error.code").value("INVITE_USED"));
	}

	@Test
	void anExpiredTokenIs410AndAMadeUpOneIs404() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "venc@exemplo.com");
		mvc.perform(access(p, "venc@exemplo.com")).andExpect(status().isAccepted());
		String token = awaitToken("venc@exemplo.com");
		jdbc.update("UPDATE patient_access_tokens SET expires_at = now() - interval '1 second' WHERE tenant_id = ?", p.tenantId());

		mvc.perform(exchange(token)).andExpect(status().isGone()).andExpect(jsonPath("$.error.code").value("INVITE_EXPIRED"));
		mvc.perform(exchange("x".repeat(43))).andExpect(status().isNotFound());
	}

	@Test
	void showsOnlyThePatientsUpcomingSessionsWithMeetOnlyOnConfirmedOnlineOnes() throws Exception {
		Psychologist p = fx.psychologist();
		UUID me = fx.patient(p.tenantId(), "eu@exemplo.com");
		UUID other = fx.patient(p.tenantId(), "outro@exemplo.com");
		UUID series = fx.series(p.tenantId(), me, p.serviceId());
		Instant now = Instant.now();
		fx.appointment(p.tenantId(), me, p.serviceId(), ahead(24), "CONFIRMED", "ONLINE", "https://meet.google.com/aaa", series, now);
		fx.appointment(p.tenantId(), me, p.serviceId(), ahead(48), "PENDING", "ONLINE", "https://meet.google.com/segredo", null, now);
		fx.appointment(p.tenantId(), me, p.serviceId(), ahead(72), "CANCELLED", "IN_PERSON", null, null, now);
		fx.appointment(p.tenantId(), me, p.serviceId(), ahead(-48), "COMPLETED", "IN_PERSON", null, null, now);
		fx.appointment(p.tenantId(), other, p.serviceId(), ahead(96), "CONFIRMED", "IN_PERSON", null, null, now);

		Cookie cookie = enter(p, "EU@exemplo.com");
		MvcResult res = mvc.perform(get("/api/v1/public/patient/sessions").cookie(cookie)).andExpect(status().isOk())
				.andExpect(jsonPath("$.psychologist.slug").value(p.slug())).andExpect(jsonPath("$.psychologist.name").value(p.name()))
				.andExpect(jsonPath("$.upcoming.length()").value(2)).andExpect(jsonPath("$.upcoming[0].status").value("CONFIRMED"))
				.andExpect(jsonPath("$.upcoming[0].recurring").value(true))
				.andExpect(jsonPath("$.upcoming[0].meetUrl").value("https://meet.google.com/aaa"))
				.andExpect(jsonPath("$.upcoming[1].status").value("PENDING")).andExpect(jsonPath("$.upcoming[1].recurring").value(false))
				.andExpect(jsonPath("$.upcoming[1].meetUrl").doesNotExist()).andReturn();
		assertThat(res.getResponse().getContentAsString()).doesNotContain("outro@").doesNotContain("segredo");
	}

	@Test
	void anotherPsychologistWithTheSameEmailDoesNotLeakAcrossCompanies() throws Exception {
		Psychologist a = fx.psychologist();
		Psychologist b = fx.psychologist();
		UUID ca = fx.patient(a.tenantId(), "mesmo@exemplo.com");
		UUID cb = fx.patient(b.tenantId(), "mesmo@exemplo.com");
		Instant now = Instant.now();
		fx.appointment(a.tenantId(), ca, a.serviceId(), ahead(24), "CONFIRMED", "IN_PERSON", null, null, now);
		fx.appointment(b.tenantId(), cb, b.serviceId(), ahead(30), "CONFIRMED", "IN_PERSON", null, null, now);
		fx.appointment(b.tenantId(), cb, b.serviceId(), ahead(31), "CONFIRMED", "IN_PERSON", null, null, now);

		Cookie cookie = enter(a, "mesmo@exemplo.com");
		mvc.perform(get("/api/v1/public/patient/sessions").cookie(cookie)).andExpect(status().isOk())
				.andExpect(jsonPath("$.psychologist.slug").value(a.slug())).andExpect(jsonPath("$.upcoming.length()").value(1));
	}

	@Test
	void thePatientCookieNeverOpensThePanelAndThePanelJwtNeverOpensThePatientArea() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "misto@exemplo.com");
		Cookie patient = enter(p, "misto@exemplo.com");
		mvc.perform(get("/api/v1/appointments").cookie(patient)).andExpect(status().isUnauthorized());

		Session panel = auth.session();
		mvc.perform(get("/api/v1/public/patient/sessions").cookie(new Cookie("psy_patient", panel.token())))
				.andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/public/patient/sessions").header("Authorization", panel.bearer()))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void withoutACookieIs401AndAfterLogoutTheListIs401Again() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "sair@exemplo.com");
		mvc.perform(get("/api/v1/public/patient/sessions")).andExpect(status().isUnauthorized());

		Cookie cookie = enter(p, "sair@exemplo.com");
		mvc.perform(get("/api/v1/public/patient/sessions").cookie(cookie)).andExpect(status().isOk());
		MvcResult out = mvc.perform(post("/api/v1/public/patient/logout").cookie(cookie)).andExpect(status().isCreated())
				.andReturn();
		assertThat(out.getResponse().getHeader("Set-Cookie")).contains("psy_patient=;").contains("Max-Age=0");
	}

	@Test
	void aSuspendedCompanyClosesThePatientArea() throws Exception {
		Psychologist p = fx.psychologist();
		fx.patient(p.tenantId(), "susp@exemplo.com");
		Cookie cookie = enter(p, "susp@exemplo.com");
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", p.tenantId());
		mvc.perform(get("/api/v1/public/patient/sessions").cookie(cookie)).andExpect(status().isUnauthorized());
	}
}

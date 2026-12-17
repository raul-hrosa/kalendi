package com.rhrosa.automation.invites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.RecordingMailer;

class ForgotPasswordIT extends PostgresIT {

	private static final Pattern LINK = Pattern.compile("/convite/([\\w-]+)");
	private static final Duration QUIET = Duration.ofMillis(400);

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	RecordingMailer mailer;
	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void clean() {
		mailer.reset();
		jdbc.update("DELETE FROM rate_limits");
	}

	private static String ip() {
		return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
	}

	private MockHttpServletRequestBuilder forgot(String email, String ip) {
		return post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\"}").with(r -> {
					r.setRemoteAddr(ip);
					return r;
				});
	}

	private static String tokenIn(MailMessage m) {
		Matcher matcher = LINK.matcher(m.text());
		assertThat(matcher.find()).as(m.text()).isTrue();
		return matcher.group(1);
	}

	private void awaitSent(String email, int count) {
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(mailer.sentTo(email)).hasSize(count));
	}

	private void settle() throws InterruptedException {
		Thread.sleep(QUIET.toMillis());
	}

	@Test
	void anExistingAccountGetsTheLinkAndTheNewPasswordWorks() throws Exception {
		Session s = fx.session();
		mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		awaitSent(s.user().getEmail(), 1);
		MailMessage mail = mailer.sentTo(s.user().getEmail()).get(0);
		assertThat(mail.subject()).containsIgnoringCase("senha");

		mvc.perform(post("/api/v1/auth/invites/" + tokenIn(mail) + "/accept").contentType(MediaType.APPLICATION_JSON)
				.content("{\"password\":\"senha-nova-forte-7\"}")).andExpect(status().isOk());
		mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + s.user().getEmail() + "\",\"password\":\"senha-nova-forte-7\"}"))
				.andExpect(status().isOk());
	}

	@Test
	void anUnknownEmailGetsTheSameAnswerAndNothingIsSent() throws Exception {
		Session s = fx.session();
		String real = mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		String unknown = mvc.perform(forgot("ninguem-aqui@exemplo.com", ip())).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString();
		assertThat(unknown).isEqualTo(real);
		awaitSent(s.user().getEmail(), 1);
		settle();
		assertThat(mailer.sent()).extracting(MailMessage::to).containsExactly(s.user().getEmail());
	}

	@Test
	void aSuspendedCompanyOrAnUnlinkedUserGetTheSameAnswerAndNoMail() throws Exception {
		Session suspended = fx.session();
		fx.suspend(suspended.tenant());
		var loose = fx.user();
		for (String email : List.of(suspended.user().getEmail(), loose.getEmail())) {
			mvc.perform(forgot(email, ip())).andExpect(status().isOk()).andExpect(content().json("{\"ok\":true}"));
		}
		settle();
		assertThat(mailer.sent()).isEmpty();
	}

	@Test
	void theAnswerDoesNotWaitForTheMail() throws Exception {
		Session s = fx.session();
		mailer.delaySends(1200);
		long start = System.nanoTime();
		mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk());
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(900));
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(mailer.sentTo(s.user().getEmail())).hasSize(1));
	}

	@Test
	void aFailingMailProviderStillAnswersTheSame() throws Exception {
		Session s = fx.session();
		mailer.failSends(true);
		mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		settle();
		assertThat(mailer.sent()).isEmpty();
	}

	@Test
	void theFourthRequestForTheSameEmailInAnHourAnswersTheSameButSendsNothing() throws Exception {
		Session s = fx.session();
		for (int i = 0; i < 4; i++) {
			mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		}
		awaitSent(s.user().getEmail(), 3);
		settle();
		assertThat(mailer.sentTo(s.user().getEmail())).hasSize(3);
	}

	@Test
	void theSixthRequestFromTheSameIpAnswersTheSameButSendsNothing() throws Exception {
		String ip = ip();
		List<Session> sessions = List.of(fx.session(), fx.session(), fx.session(), fx.session(), fx.session(), fx.session());
		for (Session s : sessions) {
			mvc.perform(forgot(s.user().getEmail(), ip)).andExpect(status().isOk());
		}
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(mailer.sent()).hasSize(5));
		settle();
		assertThat(mailer.sent()).hasSize(5);
	}

	@Test
	void aNewRequestInvalidatesThePreviousLink() throws Exception {
		Session s = fx.session();
		mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk());
		awaitSent(s.user().getEmail(), 1);
		mvc.perform(forgot(s.user().getEmail(), ip())).andExpect(status().isOk());
		awaitSent(s.user().getEmail(), 2);
		List<MailMessage> mails = mailer.sentTo(s.user().getEmail());
		String body = "{\"password\":\"senha-nova-forte-7\"}";
		mvc.perform(post("/api/v1/auth/invites/" + tokenIn(mails.get(0)) + "/accept").contentType(MediaType.APPLICATION_JSON)
				.content(body)).andExpect(status().isGone());
		mvc.perform(post("/api/v1/auth/invites/" + tokenIn(mails.get(1)) + "/accept").contentType(MediaType.APPLICATION_JSON)
				.content(body)).andExpect(status().isOk());
	}

	@Test
	void aMalformedEmailIs400() throws Exception {
		mvc.perform(forgot("isso-nao-e-email", ip())).andExpect(status().isBadRequest());
	}
}

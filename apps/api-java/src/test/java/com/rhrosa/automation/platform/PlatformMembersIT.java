package com.rhrosa.automation.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PlatformMembersIT extends PostgresIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String BASE = "/api/v1/platform";

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures auth;
	@Autowired
	PublicFixtures fx;
	@Autowired
	TokenService tokens;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	com.rhrosa.automation.support.RecordingMailer mailer;

	String operator;
	Psychologist company;

	@BeforeEach
	void setUp() {
		User op = auth.user();
		auth.makePlatformAdmin(op);
		operator = "Bearer " + tokens.sign(op.getId(), null).token();
		company = fx.company(false);
	}

	private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder req) {
		return req.header("Authorization", token).header("Origin", "http://localhost:3000");
	}

	private MockHttpServletRequestBuilder asOperator(MockHttpServletRequestBuilder req) {
		return as(operator, req);
	}

	private JsonNode json(MvcResult r) throws Exception {
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	private JsonNode invite(String email, String body) throws Exception {
		return json(mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/invites"))
				.contentType(MediaType.APPLICATION_JSON).content(body == null ? "{\"email\":\"" + email + "\"}" : body))
				.andExpect(status().isCreated()).andReturn());
	}

	private UUID memberId() {
		return jdbc.queryForObject("SELECT u.id FROM users u WHERE u.email = ?", UUID.class, company.adminEmail());
	}

	private List<String> auditActions() {
		return jdbc.queryForList("SELECT action FROM audit_logs WHERE tenant_id = ? ORDER BY created_at, id", String.class,
				company.tenantId());
	}

	// ───────────── acesso ─────────────

	@Test
	void onlyThePlatformTeamEntersTheConsole() throws Exception {
		AuthFixtures.Session panel = auth.sessionIn(auth.tenant(), MembershipRole.ADMIN);
		mvc.perform(as(panel.bearer(), get(BASE + "/tenants/" + company.tenantId() + "/members"))).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
		mvc.perform(get(BASE + "/tenants/" + company.tenantId() + "/members")).andExpect(status().isUnauthorized());
	}

	// ───────────── usuários e convites ─────────────

	@Test
	void listsMembersAndPutsPendingInvitesFirst() throws Exception {
		JsonNode revoked = invite("revogado@teste.com", null);
		JsonNode pending = invite("pendente@teste.com", "{\"email\":\"pendente@teste.com\",\"role\":\"ADMIN\"}");
		mvc.perform(asOperator(delete(BASE + "/tenants/" + company.tenantId() + "/invites/" + revoked.get("id").asString()))).andExpect(status().isOk());

		JsonNode body = json(mvc.perform(asOperator(get(BASE + "/tenants/" + company.tenantId() + "/members"))).andExpect(status().isOk()).andReturn());
		JsonNode member = body.get("members").get(0);
		assertThat(member.get("email").asString()).isEqualTo(company.adminEmail());
		assertThat(member.get("role").asString()).isEqualTo("ADMIN");
		assertThat(member.get("active").asBoolean()).isTrue();
		assertThat(member.get("userId").asString()).isEqualTo(memberId().toString());

		List<String> statuses = new ArrayList<>();
		body.get("invites").forEach(i -> statuses.add(i.get("status").asString()));
		assertThat(statuses).containsExactly("PENDING", "EXPIRED");
		JsonNode first = body.get("invites").get(0);
		assertThat(first.get("id").asString()).isEqualTo(pending.get("id").asString());
		assertThat(first.get("createdBy").get("name").asString()).isNotBlank();
		assertThat(first.has("token")).isFalse();
	}

	@Test
	void unknownCompanyIs404() throws Exception {
		mvc.perform(asOperator(get(BASE + "/tenants/" + UUID.randomUUID() + "/members"))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Empresa não encontrado"));
		mvc.perform(asOperator(get(BASE + "/tenants/nao-e-uuid/members"))).andExpect(status().isNotFound());
	}

	@Test
	void createsAnInviteLinkThatWorksAndAuditsIt() throws Exception {
		JsonNode link = invite("novo@teste.com", null);
		assertThat(link.get("role").asString()).isEqualTo("ADMIN");
		assertThat(link.get("purpose").asString()).isEqualTo("INVITE");
		assertThat(link.get("url").asString()).endsWith("/convite/" + link.get("token").asString());
		mvc.perform(get("/api/v1/auth/invites/" + link.get("token").asString())).andExpect(status().isOk());
		assertThat(auditActions()).contains("user.invited");
		assertThat(jdbc.queryForObject("SELECT metadata->>'email' FROM audit_logs WHERE tenant_id = ? AND action = 'user.invited'", String.class,
				company.tenantId())).isEqualTo("novo@teste.com");
	}

	@Test
	void anInviteIsEmailedToTheInvitedPerson() throws Exception {
		JsonNode link = invite("convidada@teste.com", null);
		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).until(() -> !mailer.sentTo("convidada@teste.com").isEmpty());
		com.rhrosa.automation.mail.MailMessage mail = mailer.sentTo("convidada@teste.com").get(0);
		assertThat(mail.text()).contains("/convite/" + link.get("token").asString());
	}

	@Test
	void refusesAnInvalidEmailAndOneThatAlreadyHasAccess() throws Exception {
		mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/invites")).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"sem-arroba\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.details[0].path").value("email"));
		mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/invites")).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + company.adminEmail() + "\"}")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT")).andExpect(jsonPath("$.error.details[0].path").value("email"));
	}

	@Test
	void revokingAnInviteKillsTheLinkAndIsAuditedOnlyOnce() throws Exception {
		JsonNode link = invite("revoga@teste.com", null);
		String url = BASE + "/tenants/" + company.tenantId() + "/invites/" + link.get("id").asString();
		mvc.perform(asOperator(delete(url))).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
		mvc.perform(get("/api/v1/auth/invites/" + link.get("token").asString())).andExpect(status().is4xxClientError());
		mvc.perform(asOperator(delete(url))).andExpect(status().isOk());
		assertThat(auditActions().stream().filter("invite.revoked"::equals).count()).isEqualTo(1);
		mvc.perform(asOperator(delete(BASE + "/tenants/" + company.tenantId() + "/invites/" + UUID.randomUUID()))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Convite não encontrado"));
	}

	@Test
	void anInviteOfAnotherCompanyCannotBeRevokedThroughThisOne() throws Exception {
		Psychologist other = fx.company(false);
		JsonNode link = json(mvc.perform(asOperator(post(BASE + "/tenants/" + other.tenantId() + "/invites")).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"x@teste.com\"}")).andExpect(status().isCreated()).andReturn());
		mvc.perform(asOperator(delete(BASE + "/tenants/" + company.tenantId() + "/invites/" + link.get("id").asString()))).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/auth/invites/" + link.get("token").asString())).andExpect(status().isOk());
	}

	@Test
	void removingAMemberTakesEffectAtOnceAndIsAudited() throws Exception {
		UUID userId = memberId();
		String panel = "Bearer " + tokens.sign(userId, company.tenantId()).token();
		mvc.perform(as(panel, get("/api/v1/services"))).andExpect(status().isOk());

		mvc.perform(asOperator(delete(BASE + "/tenants/" + company.tenantId() + "/members/" + userId))).andExpect(status().isOk())
				.andExpect(jsonPath("$.ok").value(true));
		mvc.perform(as(panel, get("/api/v1/services"))).andExpect(status().is4xxClientError());
		assertThat(auditActions()).contains("membership.removed");

		mvc.perform(asOperator(delete(BASE + "/tenants/" + company.tenantId() + "/members/" + userId))).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Vínculo não encontrado"));
	}

	@Test
	void passwordResetGivesAOneHourLinkOnlyForAMember() throws Exception {
		JsonNode link = json(mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/members/" + memberId() + "/password-reset")))
				.andExpect(status().isCreated()).andReturn());
		assertThat(link.get("purpose").asString()).isEqualTo("PASSWORD_RESET");
		assertThat(link.get("email").asString()).isEqualTo(company.adminEmail());
		assertThat(link.get("url").asString()).contains("/convite/");
		assertThat(auditActions()).contains("user.password_reset_requested");

		User stranger = auth.user();
		mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/members/" + stranger.getId() + "/password-reset")))
				.andExpect(status().isNotFound());
	}

	// ───────────── sessão de suporte ─────────────

	@Test
	void supportSessionSwapsTheCookieForAOneHourCompanyToken() throws Exception {
		MvcResult result = mvc.perform(asOperator(post(BASE + "/tenants/" + company.tenantId() + "/support-session"))
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Cliente não consegue agendar\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.tenantId").value(company.tenantId().toString()))
				.andExpect(jsonPath("$.redirectTo").value("/painel")).andExpect(jsonPath("$.expiresAt").isString())
				.andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("rhrosa_session="))).andReturn();
		String cookie = result.getResponse().getHeader("Set-Cookie");
		assertThat(cookie).contains("Max-Age=3600").contains("HttpOnly").contains("SameSite=Lax");

		String token = cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
		mvc.perform(as("Bearer " + token, get("/api/v1/services"))).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("SELECT via_support_session FROM audit_logs WHERE tenant_id = ? AND action = 'support.session_started'",
				Boolean.class, company.tenantId())).isTrue();
	}

	@Test
	void supportSessionNeedsAReasonAndAnActiveCompany() throws Exception {
		String url = BASE + "/tenants/" + company.tenantId() + "/support-session";
		mvc.perform(asOperator(post(url)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"abc\"}")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("reason"));
		mvc.perform(asOperator(post(BASE + "/tenants/" + UUID.randomUUID() + "/support-session")).contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"Motivo válido\"}")).andExpect(status().isNotFound());
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", company.tenantId());
		mvc.perform(asOperator(post(url)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Motivo válido\"}"))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("TENANT_SUSPENDED"));
	}

	// ───────────── auditoria ─────────────

	private JsonNode audit(String query) throws Exception {
		return json(mvc.perform(asOperator(get(BASE + "/audit" + query))).andExpect(status().isOk()).andReturn());
	}

	@Test
	void auditFiltersByCompanyActionPrefixAndAuthor() throws Exception {
		invite("a@teste.com", null);
		invite("b@teste.com", null);
		Psychologist other = fx.company(false);
		mvc.perform(asOperator(post(BASE + "/tenants/" + other.tenantId() + "/invites")).contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"c@teste.com\"}")).andExpect(status().isCreated());

		JsonNode items = audit("?tenantId=" + company.tenantId() + "&action=user.").get("items");
		assertThat(items.size()).isEqualTo(2);
		JsonNode entry = items.get(0);
		assertThat(entry.get("action").asString()).isEqualTo("user.invited");
		assertThat(entry.get("tenant").get("slug").asString()).isEqualTo(company.slug());
		assertThat(entry.get("actor").get("email").asString()).isNotBlank();
		assertThat(entry.get("viaSupportSession").asBoolean()).isFalse();
		assertThat(entry.get("metadata").get("email").asString()).isEqualTo("b@teste.com");

		assertThat(audit("?tenantId=" + company.tenantId() + "&action=membership.").get("items")).isEmpty();
		String actorEmail = entry.get("actor").get("email").asString();
		assertThat(audit("?tenantId=" + company.tenantId() + "&actor=" + actorEmail.substring(2, 8)).get("items").size()).isEqualTo(2);
		assertThat(audit("?tenantId=" + company.tenantId() + "&actor=" + entry.get("actor").get("id").asString()).get("items").size()).isEqualTo(2);
		assertThat(audit("?tenantId=" + company.tenantId() + "&actor=ninguem-assim").get("items")).isEmpty();
	}

	@Test
	void auditPagesByCursorFromTheNewestAndFiltersByPeriod() throws Exception {
		for (String e : List.of("p1@teste.com", "p2@teste.com", "p3@teste.com")) {
			invite(e, null);
		}
		JsonNode page1 = audit("?tenantId=" + company.tenantId() + "&limit=2");
		assertThat(page1.get("items").size()).isEqualTo(2);
		assertThat(page1.get("items").get(0).get("metadata").get("email").asString()).isEqualTo("p3@teste.com");
		String cursor = page1.get("nextCursor").asString();
		JsonNode page2 = audit("?tenantId=" + company.tenantId() + "&limit=2&cursor=" + cursor);
		assertThat(page2.get("items").size()).isEqualTo(1);
		assertThat(page2.get("items").get(0).get("metadata").get("email").asString()).isEqualTo("p1@teste.com");
		assertThat(page2.get("nextCursor").isNull()).isTrue();

		assertThat(audit("?tenantId=" + company.tenantId() + "&from=2999-01-01T00:00:00.000Z").get("items")).isEmpty();
		assertThat(audit("?tenantId=" + company.tenantId() + "&to=2000-01-01T00:00:00.000Z").get("items")).isEmpty();
		assertThat(audit("?tenantId=" + company.tenantId() + "&from=2000-01-01T00:00:00.000Z").get("items").size()).isEqualTo(3);
	}

	@Test
	void auditRejectsBadFilters() throws Exception {
		for (String bad : List.of("?limit=0", "?limit=101", "?cursor=nao-e-uuid", "?tenantId=x", "?from=ontem")) {
			mvc.perform(asOperator(get(BASE + "/audit" + bad))).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		}
	}
}

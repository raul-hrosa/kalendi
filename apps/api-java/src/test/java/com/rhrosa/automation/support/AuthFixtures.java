package com.rhrosa.automation.support;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/** Cria usuários, empresas e vínculos para os testes (sempre com nomes únicos). */
@Component
public class AuthFixtures {

	public static final String PASSWORD = "senha-correta-123";
	static final String CLINIC_HOURS = "{\"mon\":[{\"start\":\"08:00\",\"end\":\"12:00\"},{\"start\":\"13:00\",\"end\":\"18:00\"}],"
			+ "\"tue\":[{\"start\":\"08:00\",\"end\":\"12:00\"},{\"start\":\"13:00\",\"end\":\"18:00\"}],"
			+ "\"wed\":[{\"start\":\"08:00\",\"end\":\"12:00\"},{\"start\":\"13:00\",\"end\":\"18:00\"}],"
			+ "\"thu\":[{\"start\":\"08:00\",\"end\":\"12:00\"},{\"start\":\"13:00\",\"end\":\"18:00\"}],"
			+ "\"fri\":[{\"start\":\"08:00\",\"end\":\"12:00\"},{\"start\":\"13:00\",\"end\":\"18:00\"}],"
			+ "\"sat\":[],\"sun\":[]}";
	static final String CLINIC_VOCABULARY = "{\"customer\":\"paciente\",\"service\":\"especialidade\","
			+ "\"services\":\"especialidades\",\"appointment\":\"consulta\"}";

	@Autowired
	UserRepository users;
	@Autowired
	TenantRepository tenants;
	@Autowired
	MembershipRepository memberships;
	@Autowired
	PasswordEncoder encoder;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	TokenService tokens;

	/** Um usuário ADMIN de uma empresa nova, já com o token da sessão. */
	public Session session() {
		User user = user();
		Tenant tenant = tenant();
		link(user, tenant, MembershipRole.ADMIN);
		return new Session(user, tenant, tokens.sign(user.getId(), tenant.getId()).token());
	}

	/** Empresa com configurações (horário de clínica) e as duas perguntas automáticas, como no cadastro real. */
	public Session sessionWithSettings() {
		Session s = session();
		jdbc.update("INSERT INTO tenant_settings (tenant_id, business_hours, messages, vocabulary, updated_at) "
				+ "VALUES (?, ?::jsonb, '{}'::jsonb, ?::jsonb, now())", s.tenant().getId(), CLINIC_HOURS, CLINIC_VOCABULARY);
		return s;
	}

	public void addAutoFaq(Tenant tenant) {
		jdbc.update("INSERT INTO faq_entries (id, tenant_id, title, answer, keywords, source, sort_order, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'Horário de funcionamento', '(auto)', ARRAY['horario'], 'AUTO_HOURS', 0, now()),"
				+ " (gen_random_uuid(), ?, 'Serviços e valores', '(auto)', ARRAY['valor'], 'AUTO_SERVICES', 1, now())",
				tenant.getId(), tenant.getId());
	}

	public Session sessionIn(Tenant tenant, MembershipRole role) {
		User user = user();
		link(user, tenant, role);
		return new Session(user, tenant, tokens.sign(user.getId(), tenant.getId()).token());
	}

	/** Quem está logado em qual empresa, e o {@code Authorization} que prova isso. */
	public record Session(User user, Tenant tenant, String token) {
		public String bearer() {
			return "Bearer " + token;
		}
	}

	public User user() {
		String id = UUID.randomUUID().toString().substring(0, 8);
		return users.save(new User("Usuário " + id, "u-" + id + "@teste.com", encoder.encode(PASSWORD)));
	}

	public Tenant tenant() {
		String id = UUID.randomUUID().toString().substring(0, 8);
		return tenants.save(new Tenant("Empresa " + id, "e-" + id));
	}

	public Membership link(User user, Tenant tenant, MembershipRole role) {
		return memberships.save(new Membership(user, tenant, role));
	}

	public void suspend(Tenant tenant) {
		jdbc.update("UPDATE tenants SET status = 'SUSPENDED' WHERE id = ?", tenant.getId());
	}

	public void makePlatformAdmin(User user) {
		jdbc.update("UPDATE users SET platform_role = 'ADMIN' WHERE id = ?", user.getId());
	}

	public void removeLink(User user, Tenant tenant) {
		jdbc.update("DELETE FROM tenant_memberships WHERE user_id = ? AND tenant_id = ?", user.getId(),
				tenant.getId());
	}

	public void deleteUser(User user) {
		jdbc.update("DELETE FROM users WHERE id = ?", user.getId());
	}

	public void revokeSessionsAt(User user, String sqlInstant) {
		jdbc.update("UPDATE users SET sessions_valid_from = " + sqlInstant + " WHERE id = ?", user.getId());
	}

	public int auditCount(String action, UUID actor) {
		return jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = ? AND actor_user_id = ?",
				Integer.class, action, actor);
	}
}

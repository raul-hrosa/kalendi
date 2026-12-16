package com.rhrosa.automation.support;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/** Cria usuários, empresas e vínculos para os testes (sempre com nomes únicos). */
@Component
public class AuthFixtures {

	public static final String PASSWORD = "senha-correta-123";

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

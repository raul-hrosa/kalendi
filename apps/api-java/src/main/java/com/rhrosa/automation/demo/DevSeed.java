package com.rhrosa.automation.demo;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantProvisioner;
import com.rhrosa.automation.tenant.TenantRepository;

import java.time.Instant;

/**
 * Dados de desenvolvimento (spec 10): a equipe RHROSA e três empresas de ramos diferentes, para a demonstração e para
 * os testes de isolamento. Empresas que já existem são mantidas como estão; as sem histórico recebem o de
 * demonstração. Também cria ou promove um administrador da plataforma (spec 16.1).
 */
@Component
public class DevSeed {

	private static final Logger LOG = LoggerFactory.getLogger(DevSeed.class);
	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
	static final int MIN_PLATFORM_ADMIN_PASSWORD = 12;
	static final String OPERATOR_EMAIL = "operador@demo.local";

	private record SeedTenant(String name, String slug, Tenant.BusinessType type, String adminName, String adminEmail) {
	}

	private static final List<SeedTenant> TENANTS = List.of(
			new SeedTenant("Clínica Saúde", "clinica-saude", Tenant.BusinessType.CLINIC, "Administrador",
					"admin@demo.local"),
			new SeedTenant("Studio Bella", "studio-bella", Tenant.BusinessType.SALON, "Administradora Bella",
					"admin@bella.local"),
			new SeedTenant("Helena Souza Psicologia", "helena-souza", Tenant.BusinessType.PSYCHOLOGIST, "Helena Souza",
					"helena@demo.local"));

	private final UserRepository users;
	private final TenantRepository tenants;
	private final MembershipRepository memberships;
	private final TenantProvisioner provisioner;
	private final DemoData demo;
	private final PasswordEncoder encoder;
	private final JdbcClient jdbc;
	private final TransactionTemplate transactions;
	private final AuditService audit;

	DevSeed(UserRepository users, TenantRepository tenants, MembershipRepository memberships,
			TenantProvisioner provisioner, DemoData demo, PasswordEncoder encoder, JdbcClient jdbc,
			TransactionTemplate transactions, AuditService audit) {
		this.users = users;
		this.tenants = tenants;
		this.memberships = memberships;
		this.provisioner = provisioner;
		this.demo = demo;
		this.encoder = encoder;
		this.jdbc = jdbc;
		this.transactions = transactions;
		this.audit = audit;
	}

	/** Cria o que falta (idempotente). Devolve as empresas que criou agora. */
	public List<String> seed(String adminPassword, String platformPassword) {
		UUID operator = upsertUser(OPERATOR_EMAIL, "Operador RHROSA", platformPassword, true);
		LOG.info("Equipe RHROSA: {}", OPERATOR_EMAIL);
		List<String> created = new java.util.ArrayList<>();
		for (SeedTenant seed : TENANTS) {
			UUID admin = upsertUser(seed.adminEmail(), seed.adminName(), adminPassword, false);
			UUID existing = tenants.findBySlug(seed.slug()).map(Tenant::getId).orElse(null);
			UUID tenantId = existing != null ? existing : createTenant(seed, admin, operator);
			if (existing == null) {
				created.add(seed.slug());
			}
			// O psicólogo não tem conversas: o histórico dele é de sessões.
			String history = seed.type() == Tenant.BusinessType.PSYCHOLOGIST ? "appointments" : "conversations";
			int has = jdbc.sql("SELECT count(*) FROM " + history + " WHERE tenant_id = ?").param(tenantId)
					.query(Integer.class).single();
			if (has == 0) {
				DemoResult result = demo.reset(tenantId);
				LOG.info("{}: histórico de {} conversas e {} agendamentos", seed.name(), result.conversations(),
						result.appointments());
			}
		}
		return created;
	}

	private UUID createTenant(SeedTenant seed, UUID adminId, UUID operatorId) {
		return transactions.execute(status -> {
			UUID tenantId = provisioner.provision(seed.name(), seed.slug(), seed.type());
			Tenant tenant = tenants.findById(tenantId).orElseThrow();
			for (UUID userId : List.of(adminId, operatorId)) {
				memberships.save(new Membership(users.findById(userId).orElseThrow(), tenant, MembershipRole.ADMIN));
			}
			if (seed.type() == Tenant.BusinessType.PSYCHOLOGIST) {
				// Demonstração com assinatura ativa: o painel abre sem faixa de teste nem modo somente leitura.
				jdbc.sql("INSERT INTO subscriptions (tenant_id, status, plan_key, trial_ends_at, updated_at) "
						+ "VALUES (?, 'ACTIVE', 'BASIC', now(), now())").param(tenantId).update();
				users.markEmailVerified(adminId, Instant.now());
			}
			return tenantId;
		});
	}

	/** Cria ou promove um administrador da plataforma. A senha vem do ambiente, nunca da linha de comando. */
	public boolean createPlatformAdmin(String email, String name, String password) {
		FieldErrors errors = new FieldErrors();
		if (email == null || !EMAIL.matcher(email).matches()) {
			errors.add("email", "E-mail inválido");
		}
		if (name == null || name.isBlank()) {
			errors.add("name", "Informe o nome");
		}
		if (password == null || password.length() < MIN_PLATFORM_ADMIN_PASSWORD) {
			errors.add("password", "Defina PLATFORM_ADMIN_PASSWORD com pelo menos " + MIN_PLATFORM_ADMIN_PASSWORD
					+ " caracteres.");
		}
		errors.throwIfAny();
		String normalized = email.toLowerCase();
		boolean existed = users.findByEmail(normalized).isPresent();
		UUID id = upsertUser(normalized, name.strip(), password, true);
		audit.record(AuditEntry.of(existed ? "platform.admin_promoted" : "platform.admin_created", id, null, null)
				.withMetadata(Map.of("userId", id.toString(), "via", "cli")));
		LOG.info("{}: {} (administrador da plataforma)", existed ? "Promovido" : "Criado", normalized);
		return !existed;
	}

	private UUID upsertUser(String email, String name, String password, boolean platformAdmin) {
		String hash = encoder.encode(password);
		UUID id = users.findByEmail(email).map(User::getId).orElse(null);
		if (id == null) {
			id = users.save(new User(name, email, hash)).getId();
		}
		jdbc.sql("UPDATE users SET name = ?, password_hash = ?, platform_role = ?::\"PlatformRole\" "
				+ "WHERE id = ?").params(name, hash, platformAdmin ? "ADMIN" : null, id).update();
		return id;
	}
}

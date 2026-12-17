package com.rhrosa.automation.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.auth.Membership;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantProvisioner;
import com.rhrosa.automation.tenant.TenantRepository;

/** Psicólogo (ou outra empresa) provisionado de verdade, com pacientes e sessões para os testes do link público. */
@Component
public class PublicFixtures {

	private static final AtomicInteger SEQ = new AtomicInteger();

	@Autowired
	TenantProvisioner provisioner;
	@Autowired
	TenantRepository tenants;
	@Autowired
	MembershipRepository memberships;
	@Autowired
	AuthFixtures auth;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	com.rhrosa.automation.auth.TokenService tokens;
	@Autowired
	TransactionTemplate tx;

	public record Psychologist(UUID tenantId, String slug, String name, UUID serviceId, String adminEmail) {
		public String base() {
			return "/api/v1/public/psychologists/" + slug;
		}
	}

	public Psychologist psychologist() {
		return company(Tenant.BusinessType.PSYCHOLOGIST, true);
	}

	public Psychologist company(Tenant.BusinessType type, boolean publicLink) {
		String id = UUID.randomUUID().toString().substring(0, 8);
		String slug = "pb-" + id;
		UUID tenantId = tx.execute(s -> provisioner.provision("Psi " + id, slug, type));
		jdbc.update("UPDATE tenant_settings SET public_booking_enabled = ? WHERE tenant_id = ?", publicLink, tenantId);
		User admin = auth.user();
		memberships.save(new Membership(admin, tenants.findById(tenantId).orElseThrow(), MembershipRole.ADMIN));
		UUID serviceId = jdbc.queryForObject("SELECT id FROM services WHERE tenant_id = ? LIMIT 1", UUID.class, tenantId);
		return new Psychologist(tenantId, slug, "Psi " + id, serviceId, admin.getEmail());
	}

	/** JWT do painel (usuário ADMIN) da empresa, para provar que ele não abre rotas de outro tipo de sessão. */
	public String panelToken(UUID tenantId) {
		User user = auth.user();
		memberships.save(new Membership(user, tenants.findById(tenantId).orElseThrow(), MembershipRole.ADMIN));
		return tokens.sign(user.getId(), tenantId).token();
	}

	public static String phone() {
		return "+55119" + String.format("%08d", 90_000_000 + SEQ.incrementAndGet());
	}

	public UUID patient(UUID tenantId, String phone, String name, String email) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO contacts (id, tenant_id, name, phone, email, updated_at) VALUES (?, ?, ?, ?, ?, now())", id,
				tenantId, name, phone, email);
		return id;
	}

	public UUID patient(UUID tenantId, String email) {
		return patient(tenantId, phone(), "Paciente", email);
	}

	public UUID appointment(UUID tenantId, UUID contactId, UUID serviceId, Instant startsAt, String status, String modality,
			String meetUrl, UUID seriesId, Instant createdAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, status, "
				+ "modality, meet_url, series_id, created_at, updated_at) VALUES (?, ?, ?, ?, CAST('ADMIN' AS \"AppointmentSource\"), ?, ?, "
				+ "CAST(? AS \"AppointmentStatus\"), CAST(? AS \"AppointmentModality\"), ?, ?, ?, now())", id, tenantId, contactId,
				serviceId, Timestamp.from(startsAt), Timestamp.from(startsAt.plusSeconds(50 * 60)), status, modality, meetUrl,
				seriesId, Timestamp.from(createdAt));
		return id;
	}

	public UUID series(UUID tenantId, UUID contactId, UUID serviceId) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, weekday, start_time, starts_on, "
				+ "session_count) VALUES (?, ?, ?, ?, 2, '10:00', current_date, 4)", id, tenantId, contactId, serviceId);
		return id;
	}
}

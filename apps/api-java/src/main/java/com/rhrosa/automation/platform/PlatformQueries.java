package com.rhrosa.automation.platform;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Totais entre empresas para o console. O {@code @TenantId} do Hibernate filtra por uma empresa só, então somar
 * várias de uma vez exige SQL; por isso esta é a única classe fora de {@code common} que usa o JdbcClient para
 * consultas (o ArchUnit trava as demais). Só lê, sempre limitado às empresas pedidas, sem dado de paciente.
 */
@Component
class PlatformQueries {

	/** Movimento de uma empresa: agendamentos criados nos últimos dias e a última atividade. */
	record Stats(int appointments, Instant lastActivityAt) {
		static final Stats NONE = new Stats(0, null);
	}

	private final JdbcClient jdbc;

	PlatformQueries(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Map<UUID, Stats> stats(Collection<UUID> tenantIds, Instant since) {
		Map<UUID, Stats> out = new HashMap<>();
		if (tenantIds.isEmpty()) {
			return out;
		}
		jdbc.sql("""
				SELECT t.id,
				  (SELECT count(*) FROM appointments a WHERE a.tenant_id = t.id AND a.created_at >= :since),
				  (SELECT max(a.created_at) FROM appointments a WHERE a.tenant_id = t.id)
				FROM tenants t WHERE t.id IN (:ids)""").param("since", Timestamp.from(since)).param("ids", tenantIds)
				.query((rs, n) -> {
					Timestamp last = rs.getTimestamp(3);
					out.put(rs.getObject(1, UUID.class), new Stats(rs.getInt(2), last == null ? null : last.toInstant()));
					return null;
				}).list();
		return out;
	}

	// ───────────── visão geral (todas as empresas) ─────────────

	/** Agendamentos criados desde {@code since}, na plataforma inteira. */
	int appointmentsSince(Instant since) {
		return jdbc.sql("SELECT count(*) FROM appointments WHERE created_at >= :s").param("s", Timestamp.from(since))
				.query(Integer.class).single();
	}

	Map<String, Integer> tenantsByStatus() {
		Map<String, Integer> out = new HashMap<>();
		jdbc.sql("SELECT status::text, count(*) FROM tenants GROUP BY status").query((rs, n) -> {
			out.put(rs.getString(1), rs.getInt(2));
			return null;
		}).list();
		return out;
	}

	/** Empresas que criaram algum agendamento desde {@code since}. */
	Set<UUID> activeSince(Instant since) {
		Set<UUID> out = new java.util.HashSet<>();
		jdbc.sql("SELECT DISTINCT tenant_id FROM appointments WHERE created_at >= :t").param("t", Timestamp.from(since))
				.query((rs, n) -> {
					out.add(rs.getObject(1, UUID.class));
					return null;
				}).list();
		return out;
	}
}

package com.rhrosa.automation.platform;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

	/** Movimento de uma empresa: conversas e agendamentos dos últimos dias, conversas esperando gente, última atividade. */
	record Stats(int conversations, int appointments, int waitingHuman, Instant lastActivityAt) {
		static final Stats NONE = new Stats(0, 0, 0, null);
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
				  (SELECT count(*) FROM conversations c WHERE c.tenant_id = t.id AND c.created_at >= :since),
				  (SELECT count(*) FROM appointments a WHERE a.tenant_id = t.id AND a.created_at >= :since),
				  (SELECT count(*) FROM conversations c WHERE c.tenant_id = t.id AND c.status = 'OPEN' AND c.mode = 'HUMAN'),
				  (SELECT max(c.last_message_at) FROM conversations c WHERE c.tenant_id = t.id)
				FROM tenants t WHERE t.id IN (:ids)""").param("since", Timestamp.from(since)).param("ids", tenantIds)
				.query((rs, n) -> {
					Timestamp last = rs.getTimestamp(5);
					out.put(rs.getObject(1, UUID.class), new Stats(rs.getInt(2), rs.getInt(3), rs.getInt(4),
							last == null ? null : last.toInstant()));
					return null;
				}).list();
		return out;
	}

	/** Tipos de canal ativos de cada empresa, sem repetição. */
	Map<UUID, List<String>> activeChannels(Collection<UUID> tenantIds) {
		Map<UUID, java.util.Set<String>> out = new HashMap<>();
		if (tenantIds.isEmpty()) {
			return Map.of();
		}
		jdbc.sql("SELECT DISTINCT tenant_id, channel_type::text FROM channel_accounts WHERE active AND tenant_id IN (:ids)")
				.param("ids", tenantIds).query((rs, n) -> {
					out.computeIfAbsent(rs.getObject(1, UUID.class), k -> new java.util.TreeSet<>()).add(rs.getString(2));
					return null;
				}).list();
		Map<UUID, List<String>> sorted = new HashMap<>();
		out.forEach((id, types) -> sorted.put(id, List.copyOf(types)));
		return sorted;
	}
}

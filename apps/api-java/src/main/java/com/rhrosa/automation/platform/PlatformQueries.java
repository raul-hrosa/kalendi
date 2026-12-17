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

	// ───────────── visão geral (todas as empresas) ─────────────

	/** Totais da plataforma inteira. */
	record Totals(int conversations30d, int messages30d, int appointments30d, int conversationsThisMonth,
			int messagesThisMonth, int failedExecutions24h, int failedMessages24h, int waitingHuman) {
	}

	Totals totals(Instant since30, Instant monthFrom, Instant since24h) {
		return jdbc.sql("""
				SELECT
				  (SELECT count(*) FROM conversations WHERE created_at >= :s30),
				  (SELECT count(*) FROM messages WHERE created_at >= :s30),
				  (SELECT count(*) FROM appointments WHERE created_at >= :s30),
				  (SELECT count(*) FROM conversations WHERE created_at >= :month),
				  (SELECT count(*) FROM messages WHERE created_at >= :month),
				  (SELECT count(*) FROM automation_executions WHERE status = 'FAILED' AND updated_at >= :s24),
				  (SELECT count(*) FROM messages WHERE delivery_status = 'FAILED' AND created_at >= :s24),
				  (SELECT count(*) FROM conversations WHERE status = 'OPEN' AND mode = 'HUMAN')""")
				.param("s30", Timestamp.from(since30)).param("month", Timestamp.from(monthFrom))
				.param("s24", Timestamp.from(since24h))
				.query((rs, n) -> new Totals(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
						rs.getInt(6), rs.getInt(7), rs.getInt(8)))
				.single();
	}

	Map<String, Integer> tenantsByStatus() {
		Map<String, Integer> out = new HashMap<>();
		jdbc.sql("SELECT status::text, count(*) FROM tenants GROUP BY status").query((rs, n) -> {
			out.put(rs.getString(1), rs.getInt(2));
			return null;
		}).list();
		return out;
	}

	/** Conversas esperando atendente há mais que {@code since}, por empresa. */
	Map<UUID, Integer> waitingHumanBefore(Instant since) {
		return counts("""
				SELECT tenant_id, count(*) FROM conversations WHERE status = 'OPEN' AND mode = 'HUMAN'
				  AND (handed_off_at < :t OR (handed_off_at IS NULL AND last_message_at < :t)) GROUP BY tenant_id""", since);
	}

	Map<UUID, Integer> failedExecutionsSince(Instant since) {
		return counts("SELECT tenant_id, count(*) FROM automation_executions WHERE status = 'FAILED' AND updated_at >= :t GROUP BY tenant_id", since);
	}

	Map<UUID, Integer> failedMessagesSince(Instant since) {
		return counts("SELECT tenant_id, count(*) FROM messages WHERE delivery_status = 'FAILED' AND created_at >= :t GROUP BY tenant_id", since);
	}

	/** Empresas com alguma conversa com mensagem desde {@code since}. */
	java.util.Set<UUID> activeSince(Instant since) {
		return counts("SELECT tenant_id, count(*) FROM conversations WHERE last_message_at >= :t GROUP BY tenant_id", since).keySet();
	}

	private Map<UUID, Integer> counts(String sql, Instant t) {
		Map<UUID, Integer> out = new HashMap<>();
		jdbc.sql(sql).param("t", Timestamp.from(t)).query((rs, n) -> {
			out.put(rs.getObject(1, UUID.class), rs.getInt(2));
			return null;
		}).list();
		return out;
	}

	/** Mensagens entregues no mês (todos os canais) por empresa. */
	Map<UUID, Integer> deliveredIn(String period) {
		Map<UUID, Integer> out = new HashMap<>();
		jdbc.sql("SELECT tenant_id, sum(delivered_count) FROM usage_counters WHERE period = :p GROUP BY tenant_id")
				.param("p", period).query((rs, n) -> {
					out.put(rs.getObject(1, UUID.class), rs.getInt(2));
					return null;
				}).list();
		return out;
	}

	/** Conversas iniciadas e balões do bot desde {@code since}, por empresa. */
	record Chattiness(int conversations, int botMessages) {
	}

	Map<UUID, Chattiness> chattinessSince(Instant since) {
		Map<UUID, Chattiness> out = new HashMap<>();
		jdbc.sql("""
				SELECT c.tenant_id, count(DISTINCT c.id), count(m.id) FILTER (WHERE m.sender_type = 'BOT')
				  FROM conversations c LEFT JOIN messages m ON m.conversation_id = c.id AND m.tenant_id = c.tenant_id
				 WHERE c.created_at >= :t GROUP BY c.tenant_id""").param("t", Timestamp.from(since)).query((rs, n) -> {
					out.put(rs.getObject(1, UUID.class), new Chattiness(rs.getInt(2), rs.getInt(3)));
					return null;
				}).list();
		return out;
	}

	/** Balões enviados pela empresa no período, por tipo de remetente ({@code BOT}, {@code HUMAN}). */
	Map<String, Integer> outboundBySender(UUID tenantId, Instant from, Instant to) {
		Map<String, Integer> out = new HashMap<>();
		jdbc.sql("""
				SELECT sender_type::text, count(*) FROM messages WHERE tenant_id = :id AND direction = 'OUTBOUND'
				   AND sender_type IN ('BOT', 'HUMAN') AND created_at >= :from AND created_at < :to GROUP BY sender_type""")
				.param("id", tenantId).param("from", Timestamp.from(from)).param("to", Timestamp.from(to))
				.query((rs, n) -> {
					out.put(rs.getString(1), rs.getInt(2));
					return null;
				}).list();
		return out;
	}
}

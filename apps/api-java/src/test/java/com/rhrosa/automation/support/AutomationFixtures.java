package com.rhrosa.automation.support;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.support.AuthFixtures.Session;

/** Empresa pronta para conversar com o bot: módulos ligados, fluxo, canal simulador e um serviço. */
@Component
public class AutomationFixtures {

	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	/** Uma empresa de teste, com tudo o que o runner precisa. */
	public record Shop(Session session, UUID channelId, UUID serviceId) {
		public UUID tenantId() {
			return session.tenant().getId();
		}
	}

	/** Agendamento e dúvidas ligados, um serviço de 30 minutos e as perguntas automáticas. */
	public Shop shop() {
		return shop(true, true);
	}

	public Shop shop(boolean scheduling, boolean faq) {
		Session s = fx.sessionWithSettings();
		UUID tenant = s.tenant().getId();
		if (scheduling) {
			module(tenant, "scheduling", 0);
		}
		if (faq) {
			module(tenant, "faq", 1);
		}
		jdbc.update("INSERT INTO automation_flows (id, tenant_id, key, name, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'core_v1', 'Fluxo principal', now())", tenant);
		fx.addAutoFaq(s.tenant());
		UUID service = jdbc.queryForObject("INSERT INTO services (id, tenant_id, name, duration_minutes, price, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'Consulta', 30, 150.00, now()) RETURNING id", UUID.class,
				tenant);
		return new Shop(s, channel(tenant, "SIMULATOR"), service);
	}

	public UUID channel(UUID tenant, String type) {
		return jdbc.queryForObject("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, ?::\"ChannelType\", ?, now()) RETURNING id", UUID.class,
				tenant, type, type.toLowerCase() + "-" + UUID.randomUUID());
	}

	private void module(UUID tenant, String key, int order) {
		jdbc.update("INSERT INTO tenant_modules (tenant_id, module_key, enabled, sort_order, updated_at) "
				+ "VALUES (?, ?, true, ?, now())", tenant, key, order);
	}

	/** A conversa inteira, em ordem: direção, quem enviou, tipo, texto, entrega e conteúdo original. */
	public List<Map<String, Object>> transcript(UUID conversationId) {
		return jdbc.queryForList("SELECT direction::text AS direction, sender_type::text AS sender, "
				+ "message_type::text AS type, content, delivery_status::text AS delivery, payload::text AS payload "
				+ "FROM messages WHERE conversation_id = ? ORDER BY seq", conversationId);
	}
}

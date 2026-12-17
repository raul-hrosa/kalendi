package com.rhrosa.automation.demo;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.channels.ChannelSecrets;
import com.rhrosa.automation.channels.whatsapp.WhatsAppProperties;
import com.rhrosa.automation.config.AppProperties;

import tools.jackson.databind.json.JsonMapper;

/**
 * Só desenvolvimento: liga o número de teste da Meta (WHATSAPP_PHONE_NUMBER_ID) a uma empresa, criando ou atualizando a
 * conta do canal WHATSAPP_CLOUD dela. Com CHANNEL_SECRETS_KEY, o token do ambiente vai criptografado para o banco; sem
 * a chave, nada é gravado e o envio usa o token do ambiente. Em produção a conexão é pelo Embedded Signup.
 */
@Component
public class WhatsAppLink {

	public record Result(UUID accountId, String tenantName, boolean tokenSealed) {
	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;
	private final WhatsAppProperties whatsapp;
	private final AppProperties app;

	WhatsAppLink(JdbcClient jdbc, WhatsAppProperties whatsapp, AppProperties app) {
		this.jdbc = jdbc;
		this.whatsapp = whatsapp;
		this.app = app;
	}

	public Result link(String slug, String phoneNumberId, String businessAccountId) {
		if (app.production()) {
			throw new IllegalStateException("A ligação do WhatsApp por variável é só para desenvolvimento");
		}
		var tenant = jdbc.sql("SELECT id, name FROM tenants WHERE slug = ?").param(slug)
				.query((rs, i) -> Map.entry((UUID) rs.getObject("id"), rs.getString("name"))).optional()
				.orElseThrow(() -> new IllegalStateException("Empresa \"" + slug + "\" não encontrada (rode o seed?)"));
		UUID owner = jdbc.sql("SELECT tenant_id FROM channel_accounts WHERE channel_type = 'WHATSAPP_CLOUD'::\"ChannelType\" "
				+ "AND external_id = ?").param(phoneNumberId).query(UUID.class).optional().orElse(null);
		if (owner != null && !owner.equals(tenant.getKey())) {
			throw new IllegalStateException("O número " + tail(phoneNumberId) + " já está ligado a outra empresa");
		}
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("phoneNumberId", phoneNumberId);
		if (businessAccountId != null) {
			config.put("wabaId", businessAccountId);
		}
		boolean sealed = whatsapp.secretsKey() != null && whatsapp.accessToken() != null;
		if (sealed) {
			config.put("accessTokenEnc", ChannelSecrets.encrypt(whatsapp.accessToken(), whatsapp.secretsKey()));
		}
		UUID id = jdbc.sql("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, active, config, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'WHATSAPP_CLOUD'::\"ChannelType\", ?, true, ?::jsonb, now()) "
				+ "ON CONFLICT (channel_type, external_id) DO UPDATE SET active = true, config = EXCLUDED.config, "
				+ "updated_at = now() RETURNING id").param(tenant.getKey()).param(phoneNumberId)
				.param(JSON.writeValueAsString(config)).query(UUID.class).single();
		return new Result(id, tenant.getValue(), sealed);
	}

	/** Identificadores aparecem só pelo final no terminal e nas mensagens. */
	static String tail(String value) {
		return "…" + value.substring(Math.max(0, value.length() - 4));
	}
}

package com.rhrosa.automation.tenant;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

/**
 * Cria a empresa da psicóloga a partir do modelo: configurações (horário e intervalo), plano e a sessão padrão.
 *
 * <p>Usa JDBC de propósito, e é a única classe fora de {@code common} autorizada a isso: a empresa ainda não existe,
 * então não há tenant no contexto para o filtro do Hibernate, e cada linha leva o {@code tenant_id} explícito do
 * registro que acabou de ser criado. Só roda dentro de uma transação de quem chama (tudo ou nada).
 */
@Component
public class TenantProvisioner {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int BASIC_PRICE_CENTS = 1990;
	private static final String TIMEZONE = "America/Sao_Paulo";

	private final JdbcClient jdbc;

	TenantProvisioner(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Devolve o id da empresa criada. */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID provision(String name, String slug) {
		return provision(name, slug, TIMEZONE);
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public UUID provision(String name, String slug, String timezone) {
		BusinessTemplates.Template template = BusinessTemplates.psychologist();
		UUID tenantId = UUID.randomUUID();
		jdbc.sql("INSERT INTO tenants (id, name, slug, business_type, timezone, updated_at) "
				+ "VALUES (?, ?, ?, 'PSYCHOLOGIST', ?, now())").params(tenantId, name, slug, timezone).update();

		jdbc.sql("INSERT INTO tenant_settings (tenant_id, business_hours, slot_interval_minutes, updated_at) "
				+ "VALUES (?, CAST(? AS jsonb), ?, now())")
				.params(tenantId, JSON.writeValueAsString(BusinessHoursJson.toStored(template.businessHours())),
						template.slotIntervalMinutes())
				.update();

		// As colunas de franquia de mensagens são do produto antigo e seguem obrigatórias no banco: ficam em zero.
		jdbc.sql("INSERT INTO tenant_plans (tenant_id, plan, monthly_price_cents, setup_fee_cents, included_messages, "
				+ "overage_price_cents, started_at) VALUES (?, 'ESSENTIAL', ?, 0, 0, 0, CURRENT_DATE)")
				.params(tenantId, BASIC_PRICE_CENTS).update();

		BusinessTemplates.Service s = template.service();
		jdbc.sql("INSERT INTO services (id, tenant_id, name, description, duration_minutes, price, sort_order, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, ?, ?, ?, CAST(? AS numeric), 0, now())")
				.params(tenantId, s.name(), s.description(), s.durationMinutes(), BigDecimal.valueOf(s.price()))
				.update();
		return tenantId;
	}

	/** Teste grátis do cadastro self-service (plano básico). */
	@Transactional(propagation = Propagation.MANDATORY)
	public void startTrial(UUID tenantId, Instant trialEndsAt) {
		jdbc.sql("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, ?, now())")
				.params(tenantId, Timestamp.from(trialEndsAt)).update();
		// O item do plano, com o preço de hoje do catálogo, e o primeiro fato do histórico.
		jdbc.sql("INSERT INTO subscription_items (id, tenant_id, kind, item_key, price_cents, starts_at) "
				+ "SELECT gen_random_uuid(), ?, 'PLAN', key, monthly_price_cents, now() FROM plans WHERE key = 'BASIC'")
				.param(tenantId).update();
		jdbc.sql("INSERT INTO subscription_events (id, tenant_id, type, data) "
				+ "VALUES (gen_random_uuid(), ?, 'trial_started', jsonb_build_object('trialEndsAt', ?::text))")
				.params(tenantId, trialEndsAt.toString()).update();
	}
}
